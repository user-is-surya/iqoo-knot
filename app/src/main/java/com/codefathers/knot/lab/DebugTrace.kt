package com.codefathers.knot.lab

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File

/**
 * Debug builds only: what Knot read and what Gemma answered, kept in the app's private storage
 * so a wrong card can be traced to its cause. Never in a release build, never sent anywhere.
 */
object DebugTrace {
    fun write(context: Context, what: String, body: String) {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        runCatching {
            val dir = File(context.filesDir, "debug").apply { mkdirs() }
            dir.listFiles { f -> f.name.startsWith("trace-") }?.sortedBy { it.lastModified() }?.dropLast(20)?.forEach { it.delete() }
            File(dir, "trace-$what-${System.currentTimeMillis()}.txt").writeText(body)
        }
    }
}
