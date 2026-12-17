package com.codefathers.knot

import android.app.Application
import com.codefathers.knot.knots.KnotDatabase
import com.codefathers.knot.knots.KnotRepository

class KnotApp : Application() {

    /** Opened on first use, off the main thread by whoever asks first. */
    val repository: KnotRepository by lazy { KnotRepository(KnotDatabase.open(this).knots()) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: KnotApp
            private set
    }
}
