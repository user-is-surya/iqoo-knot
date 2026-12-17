package com.codefathers.knot.understand.llm

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.codefathers.knot.understand.ModelKnot
import com.codefathers.knot.understand.Reading
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** One model file on disk and how to run it. */
data class ModelSpec(val file: File, val gpu: Boolean) {
    val label: String
        get() = file.name.removeSuffix(".litertlm").lowercase().removeSuffix("-gpu").removeSuffix("-it") + if (gpu) "-gpu" else "-cpu"
}

/** What Gemma found, one knot at a time, as it writes. */
sealed interface ReadEvent {
    data class Loading(val model: String) : ReadEvent
    data class Found(val knot: ModelKnot) : ReadEvent
    data class Done(
        val model: String, val loadMs: Long?, val firstMs: Long?, val totalMs: Long, val count: Int,
        /** Catch-up lines as (message number, what changed), when asked for. */
        val digest: List<Pair<Int, String>> = emptyList(),
    ) : ReadEvent
    data class Failed(val reason: String) : ReadEvent
}

/**
 * Gemma on the phone. Loads lazily, stays warm for a few minutes after the last use (so a
 * second capture is fast), and lets go of its memory when idle or when Android asks.
 */
object Gemma {
    private const val TAG = "Knot.Llm"
    private const val KEEP_WARM_MS = 5 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var engine: Engine? = null
    private var base: Conversation? = null
    private var loaded: ModelSpec? = null
    private var withVision = false
    private var releaseJob: Job? = null

    /** Models on this phone, best first. A file models/.prefer containing "cpu" puts CPU first. */
    fun candidates(context: Context): List<ModelSpec> {
        val dirs = listOfNotNull(File(context.filesDir, "models"), context.getExternalFilesDir("models"))
        fun find(name: String) = dirs.map { File(it, name) }.firstOrNull { it.isFile && it.length() > 100_000_000 }
        val big = totalRamGb(context) >= 11
        val list = buildList {
            if (big) find("gemma-4-E4B-it-gpu.litertlm")?.let { add(ModelSpec(it, gpu = true)) }
            find("gemma-4-E2B-it-gpu.litertlm")?.let { add(ModelSpec(it, gpu = true)) }
            find("gemma-4-E2B-it.litertlm")?.let { add(ModelSpec(it, gpu = false)) }
        }
        val preferCpu = dirs.any { File(it, ".prefer").let { f -> f.isFile && f.readText().trim() == "cpu" } }
        return if (preferCpu) list.sortedBy { it.gpu } else list
    }

    fun available(context: Context) = candidates(context).isNotEmpty()

    val isWarm: Boolean get() = loaded != null

    /** The label of the loaded model, for "filled by". */
    fun currentLabel(): String = loaded?.label ?: "gemma"

    /** Start loading in the background, as early as possible (side key, menu tap). */
    fun warmUp(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { lock.withLock { ensureLoaded(app) } } }
    }

    /** Free the model now (Android is low on memory, or the app went away). */
    fun releaseNow() {
        scope.launch { lock.withLock { if (loaded != null) { release(); Log.i(TAG, "released on request") } } }
    }

    /** Reads a transcript and streams the knots Gemma finds. */
    fun read(context: Context, prompt: String): Flow<ReadEvent> = callbackFlow {
        val app = context.applicationContext
        lock.lock()
        var conv: Conversation? = null
        try {
            val t0 = SystemClock.elapsedRealtime()
            val wasWarm = loaded != null
            if (!wasWarm) candidates(app).firstOrNull()?.let { trySend(ReadEvent.Loading(it.label)) }
            val spec = ensureLoaded(app)
            if (spec == null) {
                trySend(ReadEvent.Failed("no model"))
                close()
            } else {
                val loadMs = if (wasWarm) null else SystemClock.elapsedRealtime() - t0
                val t1 = SystemClock.elapsedRealtime()
                val acc = StringBuilder()
                var emitted = 0
                var firstMs: Long? = null
                val c = base!!.clone()
                conv = c
                c.sendMessageAsync(
                    Message.user(prompt),
                    object : MessageCallback {
                        override fun onMessage(message: Message) {
                            acc.append(message.toString())
                            val items = JsonCut.completedItems(acc.toString(), "knots")
                            while (emitted < items.size) {
                                parse(items[emitted])?.let {
                                    if (firstMs == null) firstMs = SystemClock.elapsedRealtime() - t1
                                    trySend(ReadEvent.Found(it))
                                }
                                emitted++
                            }
                        }

                        override fun onDone() {
                            val total = SystemClock.elapsedRealtime() - t1
                            Log.i(TAG, "read model=${spec.label} load_ms=$loadMs first_ms=$firstMs total_ms=$total knots=$emitted outChars=${acc.length} promptChars=${prompt.length}")
                            com.codefathers.knot.lab.Lab.record(app, "read", spec.label, total, loadMs, firstMs, acc.length, prompt.length)
                            val digest = JsonCut.completedItems(acc.toString(), "digest").mapNotNull { item ->
                                runCatching { JSONObject(item).let { it.getInt("m") to it.getString("say").trim() } }.getOrNull()
                            }
                            com.codefathers.knot.lab.DebugTrace.write(app, "read", "PROMPT\n$prompt\n\nANSWER\n$acc")
                            trySend(ReadEvent.Done(spec.label, loadMs, firstMs, total, emitted, digest))
                            close()
                        }

                        override fun onError(throwable: Throwable) {
                            Log.w(TAG, "read failed on ${spec.label}: ${throwable.javaClass.simpleName}")
                            trySend(ReadEvent.Failed(throwable.javaClass.simpleName))
                            close()
                        }
                    },
                    responseFormat = if (spec.gpu) null else ResponseFormat.json(Reading.SCHEMA),
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "read crashed: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
            trySend(ReadEvent.Failed(t.javaClass.simpleName))
            close()
        }
        awaitClose {
            runCatching { conv?.cancelProcess() }
            runCatching { conv?.close() }
            scheduleRelease()
            lock.unlock()
        }
    }.flowOn(Dispatchers.Default)

    private fun parse(json: String): ModelKnot? = runCatching {
        val o = JSONObject(json)
        ModelKnot(
            m = if (o.has("m") && !o.isNull("m")) o.optInt("m") else null,
            type = o.optStringOrNull("type"),
            dir = o.optStringOrNull("dir"),
            title = o.optStringOrNull("title"),
            who = o.optStringOrNull("who"),
            whenPhrase = o.optStringOrNull("when"),
            where = o.optStringOrNull("where"),
            updates = o.optStringOrNull("updates"),
            quote = o.optStringOrNull("quote"),
        )
    }.getOrNull()

    private const val SEE_SYSTEM = "You copy text from pictures exactly as written, in its own script and language. " +
        "Keep the line order. Mark chat bubbles on the right with \"me:\". Write only the text, nothing else."

    /**
     * Reads the text in a picture with Gemma's vision, for scripts ML Kit can't read (Tamil,
     * Telugu, Malayalam, Kannada, Bengali). Returns null when there's no model or it fails.
     */
    suspend fun transcribe(context: Context, jpeg: ByteArray): String? = withContext(Dispatchers.Default) {
        val app = context.applicationContext
        lock.withLock {
            val t0 = SystemClock.elapsedRealtime()
            val spec = ensureLoaded(app, vision = true) ?: return@withLock null
            try {
                val conv = engine!!.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(SEE_SYSTEM),
                        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                        maxOutputToken = 700,
                    ),
                )
                conv.use { c ->
                    val out = c.sendMessage(Message.user(Contents.of(Content.ImageBytes(jpeg), Content.Text("Copy all the text in this picture.")))).toString()
                    Log.i(TAG, "see model=${spec.label} ms=${SystemClock.elapsedRealtime() - t0} chars=${out.length}")
                    com.codefathers.knot.lab.Lab.record(app, "see", spec.label, SystemClock.elapsedRealtime() - t0, outChars = out.length)
                    out
                }
            } catch (t: Throwable) {
                Log.w(TAG, "see failed on ${spec.label}: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                null
            } finally {
                scheduleRelease()
            }
        }
    }

    /** A one-off answer in plain text, with its own instructions (Ask Knot, follow-up drafts). */
    suspend fun answer(context: Context, system: String, user: String, maxTokens: Int = 160): String? = withContext(Dispatchers.Default) {
        val app = context.applicationContext
        lock.withLock {
            val t0 = SystemClock.elapsedRealtime()
            val spec = ensureLoaded(app) ?: return@withLock null
            try {
                engine!!.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(system),
                        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                        maxOutputToken = maxTokens,
                    ),
                ).use { c ->
                    val out = c.sendMessage(Message.user(user)).toString().trim()
                    Log.i(TAG, "answer model=${spec.label} ms=${SystemClock.elapsedRealtime() - t0} chars=${out.length}")
                    com.codefathers.knot.lab.Lab.record(app, "answer", spec.label, SystemClock.elapsedRealtime() - t0, outChars = out.length, inChars = user.length)
                    com.codefathers.knot.lab.DebugTrace.write(app, "answer", "SYSTEM\n$system\n\nUSER\n$user\n\nANSWER\n$out")
                    out
                }
            } catch (t: Throwable) {
                Log.w(TAG, "answer failed: ${t.javaClass.simpleName}")
                null
            } finally {
                scheduleRelease()
            }
        }
    }

    private fun ensureLoaded(context: Context, vision: Boolean = false): ModelSpec? {
        releaseJob?.cancel()
        loaded?.let { if (!vision || withVision) return it; release() }
        for (spec in candidates(context)) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val e = Engine(
                    EngineConfig(
                        modelPath = spec.file.absolutePath,
                        backend = if (spec.gpu) Backend.GPU() else Backend.CPU(),
                        visionBackend = if (!vision) null else if (spec.gpu) Backend.GPU() else Backend.CPU(),
                        maxNumImages = if (vision) 1 else null,
                        maxNumTokens = 2048,
                        cacheDir = context.cacheDir.absolutePath,
                    ),
                )
                e.initialize()
                val conv = e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(Reading.SYSTEM),
                        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                        enableResponseFormat = !spec.gpu,
                        prefillPrefaceOnInit = true,
                        maxOutputToken = 400,
                    ),
                )
                engine = e; base = conv; loaded = spec; withVision = vision
                Log.i(TAG, "load model=${spec.label} vision=$vision ms=${SystemClock.elapsedRealtime() - t0}")
                com.codefathers.knot.lab.Lab.record(context, if (vision) "load_vision" else "load", spec.label, SystemClock.elapsedRealtime() - t0)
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
        base = null; engine = null; loaded = null; withVision = false
    }

    fun totalRamGb(context: Context): Double {
        val mi = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi.totalMem / 1e9
    }
}
