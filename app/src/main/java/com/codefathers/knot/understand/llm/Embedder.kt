package com.codefathers.knot.understand.llm

import android.content.Context
import android.util.Log
import com.codefathers.knot.understand.Meaning
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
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

/**
 * EmbeddingGemma 2 (text, 270M, over 100 languages) on the phone, for Ask Knot's search by
 * meaning. Small: ~165 MB file, ~30 ms a text on a phone CPU. On a Snapdragon with a build for
 * its exact chip it runs on the NPU; otherwise on the CPU, which leaves the GPU to Gemma.
 * Loads when Ask opens, lets go a minute after the last question.
 */
object Embedder {
    private const val TAG = "Knot.Embed"
    const val FILE = "embeddinggemma-2-text-270m.litertlm"
    /** Matryoshka size: 256 numbers keep nearly all the quality for a few hundred cards, 1 KB each. */
    const val DIM = 256
    private const val KEEP_WARM_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var engine: EmbeddingEngine? = null
    private var label: String? = null
    private var releaseJob: Job? = null

    /** The plain file plus, on a Qualcomm phone with the NPU runtime, the build for its chip. */
    fun files(context: Context, profile: DeviceProfile = DeviceProfile.of(context)): List<Pair<File, Proc>> {
        val dirs = Gemma.modelDirs(context)
        return buildList {
            npuFileName(profile)?.let { n -> dirs.map { File(it, n) }.firstOrNull { it.isFile }?.let { add(it to Proc.NPU) } }
            dirs.map { File(it, FILE) }.firstOrNull { it.isFile && it.length() > 100_000_000 }?.let { add(it to Proc.CPU) }
        }
    }

    fun npuFileName(profile: DeviceProfile): String? =
        if (profile.hasQualcommNpuRuntime && profile.socModel.uppercase() in ModelDownload.EMBED_NPU.keys)
            ModelDownload.EMBED_NPU.getValue(profile.socModel.uppercase()).name else null

    fun available(context: Context) = files(context).isNotEmpty()

    /** Which model made the vectors, so vectors from another build are never compared. */
    fun modelLabel(): String = "embeddinggemma-2-270m-$DIM"

    fun warmUp(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { lock.withLock { ensure(app) } } }
    }

    /** Vectors for [texts] (already prefixed, see [Meaning]); null when the model isn't here or fails. */
    suspend fun embed(context: Context, texts: List<String>): List<FloatArray>? = withContext(Dispatchers.Default) {
        if (texts.isEmpty()) return@withContext emptyList()
        lock.withLock {
            val e = ensure(context.applicationContext) ?: return@withLock null
            val t0 = System.currentTimeMillis()
            val out = runCatching {
                val opts = EmbeddingOptions(true, true, DIM)
                texts.map { e.computeEmbedding(listOf(InputData.Text(it)), opts).embedding }
            }.onFailure { Log.w(TAG, "embed failed: ${it.message}") }.getOrNull()
            Log.i(TAG, "embed n=${texts.size} ms=${System.currentTimeMillis() - t0} on=$label")
            scheduleRelease()
            out
        }
    }

    private fun ensure(context: Context): EmbeddingEngine? {
        engine?.let { releaseJob?.cancel(); return it }
        for ((file, proc) in files(context)) {
            val t0 = System.currentTimeMillis()
            val backend = when (proc) {
                Proc.NPU -> Backend.NPU(DeviceProfile.of(context).nativeLibDir)
                Proc.GPU -> Backend.GPU()
                Proc.CPU -> Backend.CPU()
            }
            val e = runCatching {
                EmbeddingEngine(EmbeddingEngineConfig(file.absolutePath, backend, null, null, context.cacheDir.absolutePath)).also { it.initialize() }
            }.onFailure { Log.w(TAG, "load ${file.name} on $proc failed: ${it.message}") }.getOrNull() ?: continue
            engine = e; label = "${file.name.removeSuffix(".litertlm")} $proc"
            Log.i(TAG, "load ${file.name} on=$proc ms=${System.currentTimeMillis() - t0}")
            return e
        }
        return null
    }

    private fun scheduleRelease() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(KEEP_WARM_MS)
            lock.withLock { engine?.close(); engine = null; label = null; Log.i(TAG, "released") }
        }
    }

    fun releaseNow() {
        scope.launch { lock.withLock { engine?.close(); engine = null; label = null } }
    }
}
