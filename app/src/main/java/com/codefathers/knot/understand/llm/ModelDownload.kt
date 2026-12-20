package com.codefathers.knot.understand.llm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.codefathers.knot.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A model file Knot can fetch: where from (a fixed revision, so it never changes under us), its size and hash. */
data class ModelFile(val name: String, val repo: String, val revision: String, val bytes: Long, val sha256: String) {
    val url: String get() = "https://huggingface.co/litert-community/$repo/resolve/$revision/$name"
}

/**
 * Fetches Gemma the first time Knot runs: the only time Knot uses the internet. Which files
 * depends on the phone: a flagship (iQOO 16) gets E4B for quality plus E2B to fall back to when
 * hot; other phones get E2B. Resumes where it stopped, checks the SHA-256, waits for Wi-Fi
 * unless the user allows mobile data.
 */
object ModelDownload {
    private const val TAG = "Knot.Download"
    private const val WORK = "model-download"
    private const val CHANNEL = "model"

    // Google's GPU builds with multi-token prediction (uploaded Dec 17 2026)
    val E2B_GPU = ModelFile("gemma-4-E2B-it-gpu.litertlm", "gemma-4-E2B-it-litert-lm", "c6a1202a829d",
        2_386_877_044, "3128b3d7ac7f261fce24d69fb25f1c6138be9abda54f54d6693c759564121396")
    val E4B_GPU = ModelFile("gemma-4-E4B-it-gpu.litertlm", "gemma-4-E4B-it-litert-lm", "b36a48015f01",
        3_357_796_980, "06ae3ca30bb4d7f98b4a34444cf67d31ce822d71af91de7ad5b3f808d4508e2a")

    // Gemma for Qualcomm NPUs, compiled on the phone for its chip; fetched only when the user picks the NPU
    val GEMMA_NPU = ModelFile("gemma-4-E2B-it_NPU_Uncompiled.litertlm", "gemma-4-E2B-it-litert-lm", "c6a1202a829d",
        2_614_578_293, "b4f86de05f54bda24e8633ef20375b81b3fcc5dace7c6ac9f4269644267ca4aa")

    // EmbeddingGemma 2 text 270M, for Ask Knot's search by meaning (~165 MB, 100+ languages)
    private const val EMBED_REPO = "embeddinggemma-2-text-270m-litert-lm"
    private const val EMBED_REV = "9be6e8b90982"
    val EMBED = ModelFile("embeddinggemma-2-text-270m.litertlm", EMBED_REPO, EMBED_REV,
        164_626_432, "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb")

    /** Google's NPU builds of the same model, one per Snapdragon (Build.SOC_MODEL). */
    val EMBED_NPU: Map<String, ModelFile> = mapOf(
        "SM8550" to ModelFile("embeddinggemma-2-text-270m_Qualcomm_SM8550.litertlm", EMBED_REPO, EMBED_REV,
            207_896_576, "6a5043146940e738cfa9111aa445b1cdb3dc7bbef30caef367622f14ada1a895"),
        "SM8650" to ModelFile("embeddinggemma-2-text-270m_Qualcomm_SM8650.litertlm", EMBED_REPO, EMBED_REV,
            207_798_272, "7dabcb17eed982d6de4435aaf29cc56147a627f6ab20a1e37aadd7af5399457b"),
        "SM8750" to ModelFile("embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm", EMBED_REPO, EMBED_REV,
            187_596_800, "b5615709768db4ca4fb4f04514e7e41b0680ccb12dd5f90371193f7fd12e7c99"),
        "SM8850" to ModelFile("embeddinggemma-2-text-270m_Qualcomm_SM8850.litertlm", EMBED_REPO, EMBED_REV,
            202_293_248, "72992b649c812ae9e30ffa9ad88fc662e649f7b643500d28051fbd457ad0d22a"),
    )

    /** What this phone should have, best first. */
    fun wanted(tier: DeviceProfile.Tier): List<ModelFile> = when (tier) {
        DeviceProfile.Tier.FLAGSHIP -> listOf(E4B_GPU, E2B_GPU, EMBED)
        else -> listOf(E2B_GPU, EMBED)
    }

    /** [wanted], plus the NPU build of the search model when this chip has one and the runtime is in the APK. */
    fun wanted(profile: DeviceProfile): List<ModelFile> =
        wanted(profile.tier) + listOfNotNull(EMBED_NPU[profile.socModel.uppercase()]?.takeIf { profile.hasQualcommNpuRuntime })

    /** A wanted file is there when a file of that name and exact size is in a model folder. */
    fun missing(context: Context, profile: DeviceProfile = DeviceProfile.of(context)): List<ModelFile> {
        val all = wanted(profile) + listOfNotNull(GEMMA_NPU.takeIf { profile.hasQualcommNpuRuntime && ModelChoice.read(context).proc == "npu" })
        val gone = all.filter { f -> Gemma.modelDirs(context).none { File(it, f.name).let { x -> x.isFile && x.length() == f.bytes } } }
        cleanStale(context, all - gone.toSet())
        return gone
    }

    /**
     * A half-downloaded ".part" of a file that is now complete (finished, or copied in some other way)
     * is dead weight, up to gigabytes on the user's phone: delete it. Parts of files still missing stay,
     * so a stopped download can resume.
     */
    private fun cleanStale(context: Context, present: List<ModelFile>) {
        if (present.isEmpty()) return
        runCatching {
            for (dir in Gemma.modelDirs(context)) for (f in present) {
                val part = File(dir, f.name + ".part")
                if (part.isFile && part.delete()) Log.i(TAG, "deleted stale ${part.name} in ${dir.name}")
            }
        }
    }

    fun totalBytes(files: List<ModelFile>) = files.sumOf { it.bytes }

    /** Start (or keep) the download. Called on app start too, so a fresh phone fetches Gemma by itself on Wi-Fi. */
    fun start(context: Context, allowMobileData: Boolean = false) {
        if (missing(context).isEmpty()) return
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (allowMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .addTag(WORK)
            .build()
        // the user asking for mobile data replaces a job that was waiting for Wi-Fi
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, if (allowMobileData) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    data class Progress(val state: WorkInfo.State?, val done: Long, val total: Long, val file: String?, val error: String?) {
        val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }

    fun progress(context: Context): Flow<Progress> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK).map { infos ->
            val w = infos.firstOrNull()
            val data = w?.progress?.takeIf { it.keyValueMap.isNotEmpty() } ?: w?.outputData
            Progress(w?.state, data?.getLong("done", 0) ?: 0, data?.getLong("total", 0) ?: 0, data?.getString("file"), data?.getString("error"))
        }

    internal fun channel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "AI download", NotificationManager.IMPORTANCE_LOW))
        }
    }

    internal fun notification(context: Context, done: Long, total: Long) =
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setContentTitle("Downloading Knot's on-phone AI")
            .setContentText("%.1f of %.1f GB · once only, then Knot works offline".format(done / 1e9, total / 1e9))
            .setProgress(1000, if (total > 0) (done * 1000 / total).toInt() else 0, total <= 0)
            .setOngoing(true)
            .setSilent(true)
            .build()

    /** Knot's sent-bytes count when the download finished, if it finished since the phone started. */
    fun txAfterDownload(context: Context): Long? {
        val p = context.getSharedPreferences("net", Context.MODE_PRIVATE)
        val boot = System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()
        val at = p.getLong("download_done_wall", 0)
        return if (at > boot) p.getLong("tx_after_download", 0) else null
    }

    internal fun markDone(context: Context) {
        context.getSharedPreferences("net", Context.MODE_PRIVATE).edit()
            .putLong("tx_after_download", android.net.TrafficStats.getUidTxBytes(android.os.Process.myUid()))
            .putLong("download_done_wall", System.currentTimeMillis())
            .apply()
    }

    internal const val NOTIFY_ID = 4401
    internal const val TAG_LOG = TAG
}

class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(0, 0)

    private fun foreground(done: Long, total: Long): ForegroundInfo {
        ModelDownload.channel(applicationContext)
        val n = ModelDownload.notification(applicationContext, done, total)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(ModelDownload.NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(ModelDownload.NOTIFY_ID, n)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val dir = File(ctx.filesDir, "models").apply { mkdirs() }
        val files = ModelDownload.missing(ctx)
        if (files.isEmpty()) return@withContext Result.success()
        val total = ModelDownload.totalBytes(files)
        // room for the files plus a little to spare
        val free = StatFs(dir.path).availableBytes
        val partial = files.sumOf { File(dir, it.name + ".part").takeIf(File::isFile)?.length() ?: 0L }
        if (free < total - partial + 300_000_000) {
            Log.w(ModelDownload.TAG_LOG, "not enough space: free=${free / 1_000_000} MB need=${(total - partial) / 1_000_000} MB")
            return@withContext Result.failure(workDataOf("error" to "space", "total" to total))
        }
        runCatching { setForeground(foreground(0, total)) }
        var before = 0L
        try {
            for (f in files) {
                fetch(f, dir, before, total)
                before += f.bytes
                Gemma.releaseNow() // a better model may be here now
            }
            Log.i(ModelDownload.TAG_LOG, "all models ready")
            ModelDownload.markDone(ctx)
            Result.success(workDataOf("done" to total, "total" to total))
        } catch (e: IOException) {
            Log.w(ModelDownload.TAG_LOG, "download paused: ${e.javaClass.simpleName}: ${e.message?.take(100)}")
            if (runAttemptCount < 20) Result.retry() else Result.failure(workDataOf("error" to "network", "total" to total))
        } catch (e: BadFile) {
            Log.w(ModelDownload.TAG_LOG, "bad file ${e.message}")
            Result.failure(workDataOf("error" to "check", "total" to total))
        }
    }

    private class BadFile(msg: String) : Exception(msg)

    private suspend fun fetch(f: ModelFile, dir: File, before: Long, total: Long) {
        val part = File(dir, f.name + ".part")
        val target = File(dir, f.name)
        if (part.length() > f.bytes) part.delete()
        if (part.length() < f.bytes) {
            val have = part.length()
            val conn = (URL(f.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                if (have > 0) setRequestProperty("Range", "bytes=$have-")
            }
            try {
                val code = conn.responseCode
                val append = code == HttpURLConnection.HTTP_PARTIAL
                if (code != HttpURLConnection.HTTP_OK && !append) throw IOException("http $code")
                Log.i(ModelDownload.TAG_LOG, "fetch ${f.name} from=${if (append) have else 0} code=$code")
                var done = if (append) have else 0L
                var shown = -1L
                conn.inputStream.use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            if (isStopped) throw IOException("stopped")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            // tell the screen and the notification about every ~0.5%
                            val step = (before + done) * 200 / total
                            if (step != shown) {
                                shown = step
                                setProgress(workDataOf("done" to before + done, "total" to total, "file" to f.name))
                                runCatching { setForeground(foreground(before + done, total)) }
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (part.length() != f.bytes) throw IOException("short ${part.length()} of ${f.bytes}")
        }
        setProgress(workDataOf("done" to before + f.bytes, "total" to total, "file" to "checking ${f.name}"))
        val sha = sha256(part)
        if (!sha.equals(f.sha256, true)) {
            part.delete()
            throw BadFile("${f.name} sha=$sha")
        }
        if (!part.renameTo(target)) throw IOException("rename failed")
        Log.i(ModelDownload.TAG_LOG, "ready ${f.name} ${f.bytes / 1_000_000} MB")
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
