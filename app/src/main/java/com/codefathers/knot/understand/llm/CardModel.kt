package com.codefathers.knot.understand.llm

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.codefathers.knot.understand.ModelFields
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** One model file on disk and how to run it. */
data class ModelSpec(val file: File, val gpu: Boolean) {
    val label: String get() = file.name.removeSuffix(".litertlm").lowercase().removeSuffix("-gpu").removeSuffix("-it") + if (gpu) "-gpu" else "-cpu"
}

/**
 * Gemma on the phone, used only for what rules can't do well: card type, direction, title and
 * who the other side is. Loads lazily, stays warm for a minute after the last use, then frees
 * its memory.
 */
object CardModel {
    private const val TAG = "Knot.Llm"
    private const val KEEP_WARM_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var engine: Engine? = null
    private var base: Conversation? = null
    private var loaded: ModelSpec? = null
    private var releaseJob: Job? = null

    /** The best model this phone has, best first. Empty when no model is installed. */
    fun candidates(context: Context): List<ModelSpec> {
        val dirs = listOfNotNull(File(context.filesDir, "models"), context.getExternalFilesDir("models"))
        fun find(name: String) = dirs.map { File(it, name) }.firstOrNull { it.isFile && it.length() > 100_000_000 }
        val big = totalRamGb(context) >= 11
        return buildList {
            if (big) find("gemma-4-E4B-it-gpu.litertlm")?.let { add(ModelSpec(it, gpu = true)) }
            find("gemma-4-E2B-it-gpu.litertlm")?.let { add(ModelSpec(it, gpu = true)) }
            find("gemma-4-E2B-it.litertlm")?.let { add(ModelSpec(it, gpu = false)) }
        }
    }

    fun available(context: Context) = candidates(context).isNotEmpty()

    /** Start loading in the background (call when a sheet opens). */
    fun warmUp(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { lock.withLock { ensureLoaded(app) } } }
    }

    /** Fills the four fields. Returns null when no model is available or it fails. */
    suspend fun fill(context: Context, header: String, text: String): ModelFields? = withContext(Dispatchers.Default) {
        lock.withLock {
            val spec = ensureLoaded(context.applicationContext) ?: return@withLock null
            val t0 = SystemClock.elapsedRealtime()
            val reply = try {
                base!!.clone().use { c ->
                    c.sendMessage(
                        Message.user("$header\n${text.take(MAX_INPUT_CHARS)}"),
                        responseFormat = if (spec.gpu) null else ResponseFormat.json(SCHEMA),
                    ).toString()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "fill failed on ${spec.label}: ${t.javaClass.simpleName}")
                return@withLock null
            } finally {
                scheduleRelease()
            }
            val ms = SystemClock.elapsedRealtime() - t0
            val json = JsonCut.firstObject(reply, key = "card_type")
            Log.i(TAG, "fill model=${spec.label} ms=$ms parsed=${json != null} outChars=${reply.length}")
            json ?: return@withLock null
            ModelFields(
                cardType = json.optStringOrNull("card_type"),
                direction = json.optStringOrNull("direction"),
                title = json.optStringOrNull("title"),
                counterparty = json.optStringOrNull("counterparty"),
                model = spec.label,
                millis = ms,
            )
        }
    }

    private fun ensureLoaded(context: Context): ModelSpec? {
        releaseJob?.cancel()
        loaded?.let { return it }
        for (spec in candidates(context)) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val e = Engine(
                    EngineConfig(
                        modelPath = spec.file.absolutePath,
                        backend = if (spec.gpu) Backend.GPU() else Backend.CPU(),
                        maxNumTokens = 1024,
                        cacheDir = context.cacheDir.absolutePath,
                    ),
                )
                e.initialize()
                val conv = e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(SYSTEM),
                        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                        enableResponseFormat = !spec.gpu,
                        prefillPrefaceOnInit = true,
                        maxOutputToken = 96,
                    ),
                )
                engine = e; base = conv; loaded = spec
                Log.i(TAG, "load model=${spec.label} ms=${SystemClock.elapsedRealtime() - t0}")
                return spec
            } catch (t: Throwable) {
                Log.w(TAG, "load failed model=${spec.label}: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                release()
            }
        }
        return null
    }

    private fun scheduleRelease() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(KEEP_WARM_MS)
            lock.withLock { release(); Log.i(TAG, "released after idle") }
        }
    }

    private fun release() {
        runCatching { base?.close() }
        runCatching { engine?.close() }
        base = null; engine = null; loaded = null
    }

    private fun totalRamGb(context: Context): Double {
        val mi = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi.totalMem / 1e9
    }

    private const val MAX_INPUT_CHARS = 1500

    private val SYSTEM = """
        You read one message that a phone user selected and fill a small JSON card about it.
        card_type: one of refund, delivery, callback, iou, task, bill, event, travel, place, wifi, reference, contact, warranty, list, document, note.
        direction: "owed_to_you" when someone else promised the user something (a refund, a delivery, a callback, paying money back, sending something).
        "you_owe" when the user has to do or pay something. This includes promises the user made: if the header says "by me" and the message says
        the writer will do something (I'll send, naalaiku anupidren, submit pannren, kal bhej dunga), direction is "you_owe".
        "none" for plain information.
        title: a short English label, at most 6 words, without dates or amounts.
        counterparty: the other person or company, copied exactly from the message or header, or null.
        Reply with only this JSON: {"card_type": "...", "direction": "...", "title": "...", "counterparty": "..." or null}
    """.trimIndent()

    private val SCHEMA = """
        {"type":"object","additionalProperties":false,
         "required":["card_type","direction","title","counterparty"],
         "properties":{
           "card_type":{"type":"string","enum":["refund","delivery","callback","iou","task","bill","event","travel","place","wifi","reference","contact","warranty","list","document","note"]},
           "direction":{"type":"string","enum":["owed_to_you","you_owe","none"]},
           "title":{"type":"string"},
           "counterparty":{"type":["string","null"]}}}
    """.trimIndent()
}
