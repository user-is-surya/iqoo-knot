package com.codefathers.knot.capture.assist

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Text read from the app on screen, and which app it was. */
data class ScreenRead(val text: String, val sourcePackage: String?, val nodes: Int)

/**
 * Reads the app on screen when Hold to Knot asks. Some phones (One UI 9 so far)
 * don't give a third-party assistant the screen, so this is how Knot sees it.
 * It ignores all events: nothing is read in the background.
 */
class KnotReaderService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        Log.i(TAG, "reader on")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (active === this) active = null
        Log.i(TAG, "reader off")
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** The topmost app window that isn't Knot, as plain text. */
    fun readTopApp(): ScreenRead? {
        val window = windows.firstOrNull { w ->
            w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                w.root?.packageName?.toString().let { it != null && it != packageName }
        } ?: return null
        val root = window.root ?: return null
        val lines = ArrayList<String>()
        var nodes = 0
        walk(root, lines) { nodes++ }
        return ScreenRead(
            text = lines.joinToString("\n").take(MAX_CHARS),
            sourcePackage = root.packageName?.toString(),
            nodes = nodes,
        )
    }

    private fun walk(node: AccessibilityNodeInfo?, out: MutableList<String>, onNode: () -> Unit) {
        if (node == null) return
        onNode()
        if (!node.isPassword) {
            val t = node.text?.toString()?.trim()
            if (!t.isNullOrEmpty() && (out.isEmpty() || out.last() != t)) out += t
        }
        for (i in 0 until node.childCount) walk(node.getChild(i), out, onNode)
    }

    companion object {
        const val TAG = "Knot.Reader"
        private const val MAX_CHARS = 20_000

        @Volatile var active: KnotReaderService? = null
    }
}
