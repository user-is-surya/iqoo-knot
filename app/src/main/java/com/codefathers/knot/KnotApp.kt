package com.codefathers.knot

import android.app.Application
import com.codefathers.knot.knots.KnotDatabase
import com.codefathers.knot.knots.KnotRepository
import com.codefathers.knot.understand.llm.Gemma

class KnotApp : Application() {

    /** Opened on first use, off the main thread by whoever asks first. */
    val repository: KnotRepository by lazy { KnotRepository(KnotDatabase.open(this).knots()) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Gemma holds ~1.5-2 GB. It is kept warm for a few minutes so the next capture is fast,
        // but the moment Android says memory is tight, it goes.
        @Suppress("DEPRECATION")
        val tight = level in TRIM_MEMORY_RUNNING_LOW until TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_MODERATE
        if (tight) Gemma.releaseNow()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: KnotApp
            private set
    }
}
