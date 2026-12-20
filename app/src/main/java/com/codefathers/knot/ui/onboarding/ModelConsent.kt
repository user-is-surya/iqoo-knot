package com.codefathers.knot.ui.onboarding

import android.content.Context
import com.codefathers.knot.understand.llm.ModelDownload
import java.io.File

/**
 * The AI model is a 2.6 GB download, so Knot asks once before it starts (in setup, or on the
 * model card). After a yes, the download resumes by itself on later launches until it's done.
 */
object ModelConsent {
    private const val KEY = "model_download_ok"

    fun given(c: Context): Boolean =
        runCatching { c.getSharedPreferences("knot", Context.MODE_PRIVATE).getBoolean(KEY, false) }.getOrDefault(false)

    /** The user said yes: remember it and start (Wi-Fi only unless [mobileData]). */
    fun start(c: Context, mobileData: Boolean = false) {
        runCatching { c.getSharedPreferences("knot", Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply() }
        ModelDownload.start(c, allowMobileData = mobileData)
    }

    /**
     * App start: carry on a download the user already agreed to, and once every model file is on
     * the phone, delete half-downloaded leftovers (a stale .part can be hundreds of MB).
     */
    fun onAppStart(c: Context) {
        val missing = runCatching { ModelDownload.missing(c) }.getOrNull() ?: return
        if (missing.isEmpty()) cleanLeftovers(modelDirs(c))
        else if (given(c)) ModelDownload.start(c)
    }

    fun modelDirs(c: Context): List<File> = listOfNotNull(File(c.filesDir, "models"), c.getExternalFilesDir("models"))

    /** Deletes *.part files in [dirs]. Returns how many bytes were freed. */
    fun cleanLeftovers(dirs: List<File>): Long {
        var freed = 0L
        for (d in dirs) {
            val parts = d.listFiles { f -> f.isFile && f.name.endsWith(".part") } ?: continue
            for (f in parts) {
                val n = f.length()
                if (f.delete()) freed += n
            }
        }
        return freed
    }
}
