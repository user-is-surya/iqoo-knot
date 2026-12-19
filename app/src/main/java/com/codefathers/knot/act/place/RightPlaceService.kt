package com.codefathers.knot.act.place

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Knot's right-place listener. It is told only which app came to the front, and only for the few
 * apps that open knots are about; it can't read what's on screen (no window content in its
 * config). Separate from the screen reader so each can be switched on alone.
 */
class RightPlaceService : AccessibilityService() {
    private var lastPkg: String? = null
    private var lastAt = 0L

    override fun onServiceConnected() {
        instance = this
        listenTo(emptySet())
        RightPlace.retarget(this)
        Log.i("Knot.Place", "service connected")
    }

    fun listenTo(pkgs: Set<String>) {
        val info = serviceInfo ?: return
        serviceInfo = RightPlace.info(info, pkgs)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val now = SystemClock.elapsedRealtime()
        // moving between screens of the same app is one visit, not many
        if (pkg == lastPkg && now - lastAt < 30_000) { lastAt = now; return }
        lastPkg = pkg; lastAt = now
        RightPlace.opened(applicationContext, pkg)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: RightPlaceService? = null
            private set
    }
}
