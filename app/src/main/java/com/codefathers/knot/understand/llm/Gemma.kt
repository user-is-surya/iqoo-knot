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
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import org.json.JSONObject
import java.io.File

/** Which chip runs the model. */
enum class Proc { NPU, GPU, CPU }

/** One model file on disk and how to run it. */
data class ModelSpec(val file: File, val proc: Proc) {
    val gpu: Boolean get() = proc == Proc.GPU

    /** Gemma 4 E4B (the bigger one) rather than E2B. */
    val big: Boolean get() = file.name.contains("E4B", ignoreCase = true)

    val label: String get() = "gemma-4-${if (big) "e4b" else "e2b"}-${proc.name.lowercase()}"

    companion object {
        /**
         * Best first. Processor: the user's pick, else NPU, GPU, CPU (the NPU is the coolest and
         * most frugal, the CPU the slowest). Within one processor the wanted size comes first.
         * The E4B files are left out on phones below flagship unless the user asks for E4B:
         * it doesn't fit the M35's GPU and is too slow on its CPU (Spike 3).
         */
        fun order(all: List<ModelSpec>, tier: DeviceProfile.Tier, wantBig: Boolean, choice: ModelChoice): List<ModelSpec> {
            val pickedProc = Proc.entries.firstOrNull { it.name.equals(choice.proc, true) }
            return all
                .filter { !it.big || tier == DeviceProfile.Tier.FLAGSHIP || choice.model == "e4b" }
                .sortedWith(compareBy({ if (it.proc == pickedProc) -1 else it.proc.ordinal }, {
                    // on the CPU the small model wins unless E4B was asked for by name (E4B CPU ~3x slower)
                    val big = if (it.proc == Proc.CPU && choice.model != "e4b") false else wantBig
                    if (it.big == big) 0 else 1
                }))
        }

        /** Auto wants E4B on flagships unless it proved slow or the phone is hot; the user's pick wins. */
        fun wantBig(plan: LlmPlan, choice: ModelChoice): Boolean = when (choice.model) {
            "e4b" -> true
            "e2b" -> false
            else -> plan.useBig && !choice.bigTooSlow
        }

        /** E4B is "too slow" here when it writes under ~6 tokens a second (~20 characters). */
        fun tooSlow(outChars: Int, decodeMs: Long): Boolean = outChars >= 150 && decodeMs > 0 && outChars * 1000.0 / decodeMs < 20.0
    }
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var engine: Engine? = null
    private var base: Conversation? = null
    private var loaded: ModelSpec? = null
    /** The loaded engine can see pictures and hear audio. */
    private var withVision = false
    private var releaseJob: Job? = null
    private var keepWarmMs = 5 * 60_000L

    /** Where model files live: app storage, or the adb-pushable external dir during development. */
    fun modelDirs(context: Context): List<File> =
        listOfNotNull(File(context.filesDir, "models"), context.getExternalFilesDir("models"))

    /** Every model file on this phone and each way it can run. */
    fun installed(context: Context, profile: DeviceProfile = DeviceProfile.of(context)): List<ModelSpec> {
        val dirs = modelDirs(context)
        fun find(name: String) = dirs.map { File(it, name) }.firstOrNull { it.isFile && it.length() > 100_000_000 }
        return buildList {
            // NPU: only a model compiled for this exact chip, and only when Qualcomm's runtime is in the APK
            if (profile.hasQualcommNpuRuntime && profile.socModel.isNotBlank()) {
                dirs.flatMap { it.listFiles()?.toList().orEmpty() }
                    .filter { it.name.endsWith(".litertlm") && it.name.startsWith("gemma", true) && it.name.contains("_qualcomm_${profile.socModel}", true) && it.length() > 100_000_000 }
                    .forEach { add(ModelSpec(it, Proc.NPU)) }
                // Google's generic NPU build: compiled for this chip on the phone the first time (slow once, then cached)
                find(ModelDownload.GEMMA_NPU.name)?.let { add(ModelSpec(it, Proc.NPU)) }
            }
            find("gemma-4-E4B-it-gpu.litertlm")?.let { add(ModelSpec(it, Proc.GPU)) }
            find("gemma-4-E2B-it-gpu.litertlm")?.let { add(ModelSpec(it, Proc.GPU)) }
            find("gemma-4-E2B-it.litertlm")?.let { add(ModelSpec(it, Proc.CPU)) }
            find("gemma-4-E4B-it.litertlm")?.let { add(ModelSpec(it, Proc.CPU)) }
        }
    }

    /** Models on this phone, best first for this phone right now (chip, memory, heat, the user's pick). */
    fun candidates(context: Context): List<ModelSpec> {
        val profile = DeviceProfile.of(context)
        val choice = ModelChoice.read(context)
        // the on-phone NPU compile is only tried when the user picked the NPU in Settings
        val all = installed(context, profile).filter { it.file.name != ModelDownload.GEMMA_NPU.name || choice.proc == "npu" }
        return ModelSpec.order(all, profile.tier, ModelSpec.wantBig(profile.plan, choice), choice)
    }

    fun available(context: Context) = candidates(context).isNotEmpty()

    val isWarm: Boolean get() = loaded != null

    /** The label of the loaded model, for "filled by". */
    fun currentLabel(): String = loaded?.label ?: "gemma"

    /** Gemma is loaded, loading or reading: on phones with little memory the router stays out of the way. */
    fun busy(): Boolean = loaded != null || lock.isLocked

    /** Start loading in the background, as early as possible (side key, menu tap). */
    fun warmUp(context: Context, media: Boolean = false) {
        val app = context.applicationContext
        // media: a picture or voice note is coming, so load the image and audio parts now
        // rather than loading twice
        scope.launch { runCatching { lock.withLock { ensureLoaded(app, vision = media) } } }
    }

    /** Free the model now (Android is low on memory, or the app went away). */
    fun releaseNow() {
        scope.launch { lock.withLock { if (loaded != null) { release(); Log.i(TAG, "released on request") } } }
    }

    /** No output at all for this long: the read has stalled. Long chats on a mid phone take ~20 s to start. */
    private const val FIRST_OUTPUT_LIMIT_MS = 90_000L
    /** Output stopped coming for this long. */
    private const val STALL_LIMIT_MS = 30_000L
    /** One voice clip (at most 30 s of speech). */
    private const val HEAR_LIMIT_MS = 90_000L
    /** Loading Gemma with audio before the first clip (about 50 s on a mid phone). */
    private const val HEAR_TOTAL_MS = 150_000L
    /** Waiting for another Gemma job (a load can take ~50 s on a mid phone). */
    private const val LOCK_WAIT_MS = 150_000L
    @Volatile private var lastProgress = 0L

    /** Reads a transcript and streams the knots Gemma finds. */
    fun read(context: Context, prompt: String): Flow<ReadEvent> = callbackFlow {
        val app = context.applicationContext
        // a stuck engine holds the lock: don't wait on it forever, the rules still make the cards
        if (withTimeoutOrNull(LOCK_WAIT_MS) { lock.lock() } == null) {
            Log.w(TAG, "read: gemma busy for ${LOCK_WAIT_MS / 1000} s, giving up")
            trySend(ReadEvent.Failed("busy"))
            close()
            awaitClose { }
            return@callbackFlow
        }
        var conv: Conversation? = null
        var watchdog: Job? = null
        try {
            val t0 = SystemClock.elapsedRealtime()
            val wasWarm = loaded != null
            if (!wasWarm) candidates(app).firstOrNull()?.let { trySend(ReadEvent.Loading(it.label)) }
            // right after an install or force-stop the GPU can refuse the first load: try once more
            val spec = ensureLoaded(app) ?: if (candidates(app).isEmpty()) null else {
                Log.w(TAG, "read: first load failed, trying once more")
                delay(1_500)
                ensureLoaded(app)
            }
            if (spec == null) {
                trySend(ReadEvent.Failed(if (candidates(app).isEmpty()) "no model" else "load failed"))
                close()
            } else {
                val loadMs = if (wasWarm) null else SystemClock.elapsedRealtime() - t0
                val t1 = SystemClock.elapsedRealtime()
                val acc = StringBuilder()
                var emitted = 0
                var firstMs: Long? = null
                val c = base!!.clone()
                conv = c
                // the engine can stall (seen once on a phone short of memory): give up instead of
                // leaving the sheet waiting forever
                lastProgress = SystemClock.elapsedRealtime()
                watchdog = launch {
                    while (true) {
                        delay(2_000)
                        val quiet = SystemClock.elapsedRealtime() - lastProgress
                        if (quiet > (if (acc.isEmpty()) FIRST_OUTPUT_LIMIT_MS else STALL_LIMIT_MS)) {
                            Log.w(TAG, "read stalled on ${spec.label} after ${quiet} ms quiet, chars=${acc.length}")
                            runCatching { c.cancelProcess() }
                            trySend(ReadEvent.Failed("stalled"))
                            close()
                            break
                        }
                    }
                }
                c.sendMessageAsync(
                    Message.user(prompt),
                    object : MessageCallback {
                        override fun onMessage(message: Message) {
                            lastProgress = SystemClock.elapsedRealtime()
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
                            // auto mode learns once if E4B is too slow on this phone and uses E2B from then on
                            val choice = ModelChoice.read(app)
                            if (spec.big && choice.model == ModelChoice.AUTO && !choice.bigTooSlow && ModelSpec.tooSlow(acc.length, total)) {
                                Log.i(TAG, "e4b too slow here (chars=${acc.length} ms=$total), auto uses e2b next time")
                                ModelChoice.markBigTooSlow(app, true)
                            }
                            trySend(ReadEvent.Done(spec.label, loadMs, firstMs, total, emitted, digest))
                            close()
                        }

                        override fun onError(throwable: Throwable) {
                            Log.w(TAG, "read failed on ${spec.label}: ${throwable.javaClass.simpleName}")
                            trySend(ReadEvent.Failed(throwable.javaClass.simpleName))
                            close()
                        }
                    },
                    responseFormat = if (spec.proc == Proc.CPU) ResponseFormat.json(Reading.SCHEMA) else null,
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "read crashed: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
            trySend(ReadEvent.Failed(t.javaClass.simpleName))
            close()
        }
        awaitClose {
            watchdog?.cancel()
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
            was = o.optStringOrNull("was"),
        )
    }.getOrNull()

    private const val HEAR_SYSTEM = "You write down speech word for word in the language the speaker uses. " +
        "English speech stays in English letters. Speech in an Indian language goes in that language's own script " +
        "(for example Tamil in Tamil script, Hindi in Devanagari). If the speaker mixes languages, mix them the same way. " +
        "Many speakers here are from South India: listen for the language really spoken, do not assume Hindi. " +
        "Tamil sounds like: naalaiku, inniki, saayangaalam, mani, pannanum, venum, iruku, sollu, vaa, ku, -anum endings; write it in Tamil script (\u0BA8\u0BBE\u0BB3\u0BC8\u0B95\u0BCD\u0B95\u0BC1). " +
        "Hindi sounds like: kal, baje, karna, hai, hoon, ko, mujhe. Telugu: repu, cheyyali, undi. Kannada: naale, maadi, beku. Malayalam: naale, venam, aanu. " +
        "Never translate and never transliterate. Write only the words, nothing else. If there is no clear speech, only noise or music, write nothing at all; never guess or make up words."

    /**
     * Writes down what a voice note says, clip by clip (each at most 30 s, 16 kHz mono WAV).
     * The text then goes through the normal reading, so every date and amount is still checked
     * against what was said. Returns null when there's no model or it can't hear this one.
     */
    suspend fun hear(context: Context, clips: List<ByteArray>): String? {
        // the work runs on Gemma's own scope; if the engine wedges in a call we can't cancel,
        // the caller still gets an answer ("couldn't hear this") instead of waiting forever
        val job = scope.async { hearNow(context.applicationContext, clips) }
        return withTimeoutOrNull(HEAR_TOTAL_MS + HEAR_LIMIT_MS * clips.size) { job.await() }
            ?: run { if (job.isActive) Log.w(TAG, "hear gave up waiting (engine stuck?)"); null }
    }

    private suspend fun hearNow(app: Context, clips: List<ByteArray>): String? =
        lock.withLock {
            val t0 = SystemClock.elapsedRealtime()
            val spec = ensureLoaded(app, vision = true) ?: return@withLock null
            try {
                val parts = clips.mapIndexed { i, clip ->
                    var conv: Conversation? = null
                    val dog = scope.launch {
                        delay(HEAR_LIMIT_MS)
                        Log.w(TAG, "hear stalled on ${spec.label} clip=$i conv=${conv != null}, cancelling")
                        runCatching { conv?.cancelProcess() }
                    }
                    try {
                        Log.d(TAG, "hear clip=$i bytes=${clip.size} creating conversation")
                        engine!!.createConversation(
                            ConversationConfig(
                                systemInstruction = Contents.of(HEAR_SYSTEM),
                                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                                maxOutputToken = 500,
                            ),
                        ).use { c ->
                            conv = c
                            Log.d(TAG, "hear clip=$i sending")
                            c.sendMessage(Message.user(Contents.of(Content.AudioBytes(clip), Content.Text("Write down what is said, word for word, in the language actually spoken and its own script.")))).toString().trim()
                                .also { Log.d(TAG, "hear clip=$i done chars=${it.length}") }
                        }
                    } finally { dog.cancel() }
                }
                val out = parts.filter { it.isNotBlank() }.joinToString(" ")
                Log.i(TAG, "hear model=${spec.label} clips=${clips.size} ms=${SystemClock.elapsedRealtime() - t0} chars=${out.length}")
                com.codefathers.knot.lab.Lab.record(app, "hear", spec.label, SystemClock.elapsedRealtime() - t0, outChars = out.length)
                com.codefathers.knot.lab.DebugTrace.write(app, "hear", out)
                out.ifBlank { null }
            } catch (t: Throwable) {
                Log.w(TAG, "hear failed on ${spec.label}: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                null
            } finally {
                scheduleRelease()
            }
        }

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

    /** How much of a chat to hand Gemma on this phone (characters). */
    fun inputBudget(context: Context): Int = DeviceProfile.of(context).plan.inputChars

    private fun backendFor(proc: Proc, profile: DeviceProfile): Backend = when (proc) {
        Proc.NPU -> Backend.NPU(profile.nativeLibDir)
        Proc.GPU -> Backend.GPU()
        Proc.CPU -> Backend.CPU()
    }

    private fun ensureLoaded(context: Context, vision: Boolean = false): ModelSpec? {
        releaseJob?.cancel()
        val profile = DeviceProfile.of(context)
        val plan = profile.plan
        keepWarmMs = plan.keepWarmMs
        val media = vision || plan.alwaysMedia
        loaded?.let {
            // a hot phone steps down from E4B before the next read
            if (it.big && profile.hot) { Log.i(TAG, "phone is hot (${profile.thermal}), dropping ${it.label}"); release() }
            else if (!vision || withVision) return it else release()
        }
        for (spec in candidates(context)) {
            val t0 = SystemClock.elapsedRealtime()
            // multi-token prediction on flagship GPUs; if this build can't, load again without it
            val tries = if (plan.speculative && spec.proc == Proc.GPU) listOf(true, false) else listOf(false)
            for (speculative in tries) try {
                val e = Engine(
                    EngineConfig(
                        modelPath = spec.file.absolutePath,
                        backend = backendFor(spec.proc, profile),
                        // pictures go to the GPU unless the text model is on the CPU
                        visionBackend = if (!media) null else if (spec.proc == Proc.CPU) Backend.CPU() else Backend.GPU(),
                        // audio runs on the CPU (as in Google's own examples): short clips, little to gain on the GPU
                        audioBackend = if (!media) null else Backend.CPU(),
                        maxNumImages = if (media) 1 else null,
                        maxNumTokens = plan.maxTokens,
                        cacheDir = (if (spec.proc == Proc.NPU) File(context.filesDir, "npu-cache").apply { mkdirs() } else context.cacheDir).absolutePath,
                        speculativeDecodingConfig = if (speculative) SpeculativeDecodingConfig(SpeculativeDecodingMode.ON) else null,
                    ),
                )
                val conv = try {
                    e.initialize()
                    e.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(Reading.SYSTEM),
                            samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                            enableResponseFormat = spec.proc == Proc.CPU,
                            prefillPrefaceOnInit = true,
                            maxOutputToken = 400,
                        ),
                    )
                } catch (t: Throwable) { runCatching { e.close() }; throw t }
                engine = e; base = conv; loaded = spec; withVision = media
                Log.i(TAG, "load model=${spec.label} media=$media mtp=$speculative tokens=${plan.maxTokens} ms=${SystemClock.elapsedRealtime() - t0} on ${profile.describe()}")
                com.codefathers.knot.lab.Lab.record(context, if (media) "load_vision" else "load", spec.label, SystemClock.elapsedRealtime() - t0)
                return spec
            } catch (t: Throwable) {
                Log.w(TAG, "load failed model=${spec.label} mtp=$speculative: ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                release()
            }
        }
        return null
    }

    private fun scheduleRelease() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(keepWarmMs)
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
