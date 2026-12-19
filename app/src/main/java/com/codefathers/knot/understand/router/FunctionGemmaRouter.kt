package com.codefathers.knot.understand.router

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.codefathers.knot.understand.llm.DeviceProfile
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.llm.ModelChoice
import com.codefathers.knot.understand.llm.Proc
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * Tier 1: FunctionGemma 270M picks the card and the Do actions as function calls.
 * Loads lazily, prefills the tools once and clones that conversation per message, lets go
 * after the plan's keep-warm time. Any failure returns null and the rules answer.
 */
object FunctionGemmaRouter {
    private const val TAG = "Knot.Router"

    /** A FunctionGemma fine-tuned on Knot cards; used whenever it is on the phone. */
    const val TUNED_FILE = "functiongemma-knot.litertlm"
    /** The stock model from litert-community. Weak without fine-tuning, so only on when asked (Settings/debug pref router=base). */
    const val BASE_FILE = "functiongemma-270m-it.litertlm"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var engine: Engine? = null
    private var base: Conversation? = null
    private var loadedLabel: String? = null
    private var releaseJob: Job? = null

    /** The router file to use on this phone, or null for rules only. */
    fun modelFile(context: Context): File? {
        val dirs = Gemma.modelDirs(context)
        fun find(name: String) = dirs.map { File(it, name) }.firstOrNull { it.isFile && it.length() > 100_000_000 }
        find(TUNED_FILE)?.let { return it }
        val wantBase = context.getSharedPreferences(ModelChoice.PREFS, Context.MODE_PRIVATE).getString("router", null) == "base"
        return if (wantBase) find(BASE_FILE) else null
    }

    fun label(file: File): String = if (file.name == TUNED_FILE) "functiongemma-knot" else "functiongemma-base"

    /**
     * The calls for one message, or null when the router is off, not allowed to load right now,
     * slow or broken. Never throws.
     */
    suspend fun calls(context: Context, text: String, fromMe: Boolean?, sender: String?): Pair<String, List<FnCall>>? =
        withContext(Dispatchers.Default) {
            val app = context.applicationContext
            val profile = DeviceProfile.of(app)
            val plan = profile.router
            val file = modelFile(app) ?: return@withContext null
            // on mid and low phones Gemma comes first; the rules answer while it is busy
            if (!plan.alongsideGemma && Gemma.busy()) { Log.i(TAG, "skip: gemma busy on ${profile.tier}"); return@withContext null }
            if (!lock.tryLock()) { Log.i(TAG, "skip: router busy"); return@withContext null }
            try {
                val t0 = SystemClock.elapsedRealtime()
                val conv = ensureLoaded(app, file, profile) ?: return@withContext null
                val loadMs = SystemClock.elapsedRealtime() - t0
                val t1 = SystemClock.elapsedRealtime()
                val c = conv.clone()
                val reply = try {
                    val job = scope.launch { delay(plan.timeoutMs); runCatching { c.cancelProcess() } }
                    try { c.sendMessage(Message.user(RouterTools.userTurn(text, fromMe, sender, plan.inputChars))) } finally { job.cancel() }
                } finally { runCatching { c.close() } }
                val ms = SystemClock.elapsedRealtime() - t1
                val native = reply.toolCalls.map { tc -> FnCall(tc.name, tc.arguments.mapValues { it.value.toString() }) }
                val calls = native.ifEmpty { FunctionCalls.parse(reply.toString()) }
                val label = loadedLabel ?: label(file)
                Log.i(TAG, "route model=$label load=${loadMs}ms run=${ms}ms calls=${calls.joinToString { it.name }}")
                com.codefathers.knot.lab.Lab.record(app, "route", label, ms, outChars = calls.size, inChars = text.length)
                label to calls
            } catch (t: Throwable) {
                Log.w(TAG, "route failed: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                release()
                null
            } finally {
                // the sheet closed while this ran: let go now instead of keeping it warm
                if (isActive) scheduleRelease(plan.keepWarmMs) else release()
                lock.unlock()
            }
        }

    private fun ensureLoaded(context: Context, file: File, profile: DeviceProfile): Conversation? {
        releaseJob?.cancel()
        base?.let { return it }
        val plan = profile.router
        val procs = if (plan.proc == Proc.CPU) listOf(Proc.CPU) else listOf(plan.proc, Proc.CPU)
        for (proc in procs) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val e = Engine(
                    EngineConfig(
                        modelPath = file.absolutePath,
                        backend = if (proc == Proc.GPU) Backend.GPU() else Backend.CPU(),
                        maxNumTokens = plan.maxTokens,
                        cacheDir = context.cacheDir.absolutePath,
                    ),
                )
                val conv = try {
                    e.initialize()
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(RouterTools.SYSTEM),
                            tools = tools,
                            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                            automaticToolCalling = false,
                            prefillPrefaceOnInit = true,
                            maxOutputToken = 96,
                        ),
                    )
                } catch (t: Throwable) { runCatching { e.close() }; throw t }
                engine = e; base = conv; loadedLabel = label(file)
                Log.i(TAG, "load model=$loadedLabel proc=$proc ms=${SystemClock.elapsedRealtime() - t0} on ${profile.describe()}")
                com.codefathers.knot.lab.Lab.record(context, "load_router", loadedLabel!!, SystemClock.elapsedRealtime() - t0)
                return conv
            } catch (t: Throwable) {
                Log.w(TAG, "load failed proc=$proc: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                release()
            }
        }
        return null
    }

    private val tools by lazy {
        val arr = JSONArray(RouterTools.TOOLS_JSON)
        (0 until arr.length()).map { i ->
            val json = arr.getJSONObject(i).toString()
            tool(object : OpenApiTool {
                override fun getToolDescriptionJsonString(): String = json
                // never run: automaticToolCalling is off, Knot decides what happens with each call
                override fun execute(paramsJsonString: String): String = "{}"
            })
        }
    }

    private fun scheduleRelease(keepWarmMs: Long) {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(keepWarmMs)
            lock.withLock { release(); Log.i(TAG, "released after idle") }
        }
    }

    fun releaseNow() = scope.launch { lock.withLock { release() } }

    private fun release() {
        runCatching { base?.close() }
        runCatching { engine?.close() }
        base = null; engine = null; loadedLabel = null
    }
}
