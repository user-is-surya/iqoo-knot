package com.codefathers.knot.capture.assist

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.codefathers.knot.understand.ScreenNode

/** Text read from the app on screen, where each piece sat, and which app it was. */
data class ScreenRead(
    val text: String,
    val sourcePackage: String?,
    val nodes: Int,
    val pieces: List<ScreenNode>,
    val width: Int,
    val height: Int,
    /** The message list, one entry per row (message), when the app has one. */
    val rows: List<List<ScreenNode>> = emptyList(),
)

/**
 * Reads the app on screen when Hold to Knot asks. Some phones (One UI 9 so far)
 * don't give a third-party assistant the screen, so this is how Knot sees it.
 * It ignores all events: nothing is read in the background.
 */
class KnotReaderService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
        ReaderWatch.markOn(this)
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
        lastPackage = root.packageName?.toString()
        val lines = ArrayList<String>()
        val pieces = ArrayList<ScreenNode>()
        var nodes = 0
        walk(root, lines, pieces) { nodes++ }
        val screen = Rect().also { window.getBoundsInScreen(it) }
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) dumpShape(root)
        val rows = messageList(root)?.let { list ->
            (0 until list.childCount).mapNotNull { i -> list.getChild(i)?.let { row -> ArrayList<ScreenNode>().also { collect(row, it, -1, false, IntArray(1)) } } }
        }.orEmpty()
        Log.i(TAG, "rows=${rows.size} described=${rows.sumOf { r -> r.count { it.described } }} checks=${rows.sumOf { r -> r.count { it.inCheck >= 0 } }}")
        return ScreenRead(
            text = lines.joinToString("\n").take(MAX_CHARS),
            sourcePackage = root.packageName?.toString(),
            nodes = nodes,
            pieces = pieces,
            width = screen.width(),
            height = screen.height(),
            rows = rows,
        )
    }

    /** The biggest scrolling list on screen: a chat's messages. */
    private fun messageList(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        fun go(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 30) return
            val cls = n.className?.toString().orEmpty()
            if ((cls.endsWith("ListView") || cls.endsWith("RecyclerView")) && n.childCount >= 2) {
                val r = Rect().also { n.getBoundsInScreen(it) }
                val area = r.width() * r.height()
                if (area > bestArea) { best = n; bestArea = area }
            }
            for (i in 0 until n.childCount) go(n.getChild(i), depth + 1)
        }
        go(root, 0)
        return best
    }

    /** Text of one message row, with poll checkboxes numbered. Never passwords or what's being typed. */
    private fun collect(n: AccessibilityNodeInfo?, out: MutableList<ScreenNode>, check: Int, checked: Boolean, counter: IntArray) {
        if (n == null || n.isPassword || n.isEditable) return
        var c = check
        var ck = checked
        if (check < 0 && n.isCheckable && n.className?.toString().orEmpty().endsWith("CheckBox")) { c = counter[0]++; ck = n.isChecked }
        val t = n.text?.toString()?.trim()
        if (!t.isNullOrEmpty()) {
            val r = Rect().also { n.getBoundsInScreen(it) }
            out += ScreenNode(t, null, r.left, r.top, r.right, maxOf(r.bottom, r.top), described = !n.contentDescription.isNullOrBlank(), inCheck = c, checked = ck)
        }
        for (i in 0 until n.childCount) collect(n.getChild(i), out, c, ck, counter)
    }

    /**
     * Votes in a poll on screen: finds the row with this question and taps the option's checkbox.
     * Only ever called from the user's own tap on that option in Knot. Returns true when the
     * option shows as ticked afterwards.
     */
    enum class Vote { Done, Hidden, NotFound, Failed }

    /**
     * Votes in a poll on screen: finds the row with this question and taps the option's checkbox.
     * Only ever called from the user's own tap on that option in Knot. Hidden means the chat is
     * covered (by Knot's own sheet): Android doesn't let us reach windows that are fully covered.
     */
    fun vote(question: String, option: String, pkg: String? = lastPackage): Vote {
        val window = windows.firstOrNull { w -> w.root?.packageName?.toString().let { it != null && it != packageName && (pkg == null || it == pkg) } }
        if (window == null) { Log.i(TAG, "vote: chat window hidden (windows=${windows.size})"); return Vote.Hidden }
        val list = messageList(window.root ?: return Vote.Hidden)
        if (list == null) { Log.w(TAG, "vote: no message list"); return Vote.NotFound }
        for (i in 0 until list.childCount) {
            val row = list.getChild(i) ?: continue
            if (!hasText(row, question)) continue
            val box = findCheckBox(row, option)
            if (box == null) { Log.w(TAG, "vote: option not found in poll"); return Vote.NotFound }
            if (box.isChecked) { Log.i(TAG, "vote already set"); return Vote.Done }
            val ok = box.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            Log.i(TAG, "vote clicked=$ok")
            return if (ok) Vote.Done else Vote.Failed
        }
        Log.w(TAG, "vote: poll not on screen (rows=${list.childCount})")
        return Vote.NotFound
    }

    /** After Knot's sheet steps aside: wait for the chat to be reachable (up to ~2.5 s), then vote. */
    suspend fun voteWhenVisible(question: String, option: String, pkg: String? = lastPackage): Vote {
        var last = Vote.Hidden
        repeat(30) {
            kotlinx.coroutines.delay(100)
            last = vote(question, option, pkg)
            if (last != Vote.Hidden) return last
        }
        return last
    }

    /** Brings Knot's sheet back after voting. Allowed from the background because this is a bound accessibility service. */
    fun bringBack(taskId: Int) {
        runCatching { getSystemService(android.app.ActivityManager::class.java).moveTaskToFront(taskId, 0) }
            .onFailure { Log.w(TAG, "bring back failed: ${it.javaClass.simpleName}") }
    }

    private fun hasText(n: AccessibilityNodeInfo?, s: String): Boolean {
        if (n == null) return false
        if (n.text?.toString()?.trim().equals(s.trim(), ignoreCase = true)) return true
        return (0 until n.childCount).any { hasText(n.getChild(it), s) }
    }

    private fun findCheckBox(n: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isCheckable && n.isClickable && hasText(n, label)) return n
        for (i in 0 until n.childCount) findCheckBox(n.getChild(i), label)?.let { return it }
        return null
    }

    private fun walk(node: AccessibilityNodeInfo?, out: MutableList<String>, pieces: MutableList<ScreenNode>, onNode: () -> Unit) {
        if (node == null) return
        onNode()
        // never read passwords, and never what the user is still typing
        if (!node.isPassword) {
            val t = node.text?.toString()?.trim()
            if (!t.isNullOrEmpty() && !node.isEditable) {
                if (out.isEmpty() || out.last() != t) out += t
                val r = Rect().also { node.getBoundsInScreen(it) }
                if (pieces.sumOf { it.text.length } < MAX_CHARS) {
                    pieces += ScreenNode(t, node.viewIdResourceName?.substringAfter(":id/"), r.left, r.top, r.right, r.bottom)
                }
            }
        }
        for (i in 0 until node.childCount) walk(node.getChild(i), out, pieces, onNode)
    }

    /**
     * Debug builds only: the shape of the screen (view ids, classes, positions, flags) so we can
     * fit Knot to an app's layout. Message text is NOT written, only its length, apart from a
     * short list of the app's own labels (POLL, View votes, Today...).
     */
    private fun dumpShape(root: AccessibilityNodeInfo) = runCatching {
        val sb = StringBuilder()
        fun mask(cs: CharSequence?): String? {
            val t = cs?.toString()?.trim()?.replace('\n', ' ') ?: return null
            if (t.isEmpty()) return null
            return if (UI_WORDS.matches(t)) "\"$t\"" else "<${t.length}>"
        }
        fun go(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40) return
            val r = Rect().also { n.getBoundsInScreen(it) }
            sb.append("  ".repeat(depth))
                .append(n.className?.toString()?.substringAfterLast('.') ?: "?")
                .append(n.viewIdResourceName?.substringAfter(":id/")?.let { " #$it" } ?: "")
                .append(" [${r.left},${r.top},${r.right},${r.bottom}]")
                .append(if (n.isClickable) " click" else "")
                .append(if (n.isCheckable) " check" + (if (n.isChecked) "ed" else "") else "")
                .append(if (n.isEditable) " edit" else "")
                .append(mask(n.text)?.let { " t=$it" } ?: "")
                .append(mask(n.contentDescription)?.let { " d=$it" } ?: "")
                .append('\n')
            for (i in 0 until n.childCount) go(n.getChild(i), depth + 1)
        }
        go(root, 0)
        val dir = java.io.File(filesDir, "debug").apply { mkdirs() }
        java.io.File(dir, "shape-${root.packageName}-${System.currentTimeMillis()}.txt").writeText(sb.toString())
        Log.i(TAG, "shape dumped nodes=${sb.count { it == '\n' }}")
    }

    companion object {
        private val UI_WORDS = Regex("(?i)(poll|view votes|select one( or more)?|vote|votes?|today|yesterday|\\d{1,2}:\\d{2}\\s*(am|pm)?|\\d{1,2} (unread messages?)|online|typing…?|you|message|reply|forwarded|edited|deleted|photo|video|document|sticker|gif|audio|voice message|missed (voice|video) call|tap for more info|.*joined.*|.*added.*|.*left)")
        const val TAG = "Knot.Reader"
        private const val MAX_CHARS = 20_000

        @Volatile var active: KnotReaderService? = null
        /** The app the last screen read came from, so a vote goes back to the same chat. */
        @Volatile var lastPackage: String? = null
    }
}
