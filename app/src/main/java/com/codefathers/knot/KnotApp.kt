package com.codefathers.knot

import android.app.Application
import com.codefathers.knot.knots.KnotDatabase
import com.codefathers.knot.knots.KnotRepository
import com.codefathers.knot.settings.FeatureHooks
import com.codefathers.knot.settings.Features
import com.codefathers.knot.understand.llm.Gemma
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class KnotApp : Application() {

    /** Opened on first use, off the main thread by whoever asks first. */
    val database: KnotDatabase by lazy { KnotDatabase.open(this).also { com.codefathers.knot.promise.KnotWatch.start(this, it) } }
    val repository: KnotRepository by lazy { KnotRepository(database.knots(), database.activity(), database.vectors()) }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Gemma holds ~1.5-2 GB. It is kept warm for a few minutes so the next capture is fast,
        // but the moment Android says memory is tight, it goes.
        @Suppress("DEPRECATION")
        val tight = level in TRIM_MEMORY_RUNNING_LOW until TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_MODERATE
        if (tight) { Gemma.releaseNow(); com.codefathers.knot.understand.llm.Embedder.releaseNow() }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Features.start(this)
        appScope.launch { runCatching { com.codefathers.knot.capture.ShareTargets.publish(this@KnotApp) } }
        appScope.launch { FeatureHooks.restore(this@KnotApp) }
        // the 2.6 GB model is asked for once (setup or the model card); after a yes it resumes by itself.
        // Once it's all here, half-downloaded leftovers are deleted.
        appScope.launch { runCatching { com.codefathers.knot.ui.onboarding.ModelConsent.onAppStart(this@KnotApp) } }
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        lateinit var instance: KnotApp
            private set
    }
}
