package com.codefathers.knot.act.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.lab.Lab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Knot Agent: runs a reviewed [AgentScript] in another app through Knot's screen reader,
 * one visible step at a time, with Stop and Take over always on screen. It never taps a
 * final button: the script ends by pointing at it, and you press it yourself.
 */
object KnotAgent {
    private const val TAG = "Knot.Agent"
    /** Pause between steps, so you can follow along (and so can a screen recording). */
    private const val STEP_PAUSE_MS = 650L
    private const val FIND_TIMEOUT_MS = 6_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var overlay: Overlay? = null

    val running: Boolean get() = job?.isActive == true

    fun start(context: Context, script: AgentScript) {
        Guard.check(script)?.let { reason ->
            Log.w(TAG, "refused ${script.title}: $reason"); return
        }
        val svc = KnotReaderService.active
        if (svc == null) {
            Log.w(TAG, "screen reading is off, can't run ${script.title}")
            Toast.makeText(context, "Knot Agent needs Knot screen reading on (Settings → Set up).", Toast.LENGTH_LONG).show()
            return
        }
        job?.cancel()
        overlay?.remove()
        val ov = Overlay(svc, script.title, script.steps.size).also { overlay = it }
        ov.onStop = { stop(script, "stopped") }
        ov.onTakeOver = { stop(script, "taken over") }
        Lab.logAsync("agent", script.knotId, script.title, "started")
        job = scope.launch {
            try {
                for ((i, step) in script.steps.withIndex()) {
                    ov.step(i, step.say)
                    Log.i(TAG, "step ${i + 1}/${script.steps.size}: ${step.say}")
                    val ok = when (step) {
                        is Step.Open -> open(svc, step)
                        is Step.Tap -> click(svc, step.text)
                        is Step.Pick -> click(svc, step.text)
                        is Step.Type -> type(svc, step.label, step.value)
                        is Step.StopBefore -> handOver(svc, ov, step)
                    }
                    if (!ok) {
                        Log.w(TAG, "step ${i + 1} failed: ${step.say}")
                        Lab.logAsync("agent", script.knotId, script.title, "couldn't: ${step.say}")
                        ov.done("Couldn't do \"${step.say.lowercase()}\". Carry on from here yourself.")
                        return@launch
                    }
                    if (step !is Step.StopBefore) Lab.logAsync("agent", script.knotId, script.title, step.say)
                    delay(STEP_PAUSE_MS)
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                Log.w(TAG, "agent crashed: ${t.javaClass.simpleName}: ${t.message}")
                ov.done("Something went wrong. Carry on yourself.")
            }
        }
    }

    private fun stop(script: AgentScript, how: String) {
        job?.cancel()
        overlay?.remove(); overlay = null
        Log.i(TAG, "$how: ${script.title}")
        Lab.logAsync("agent", script.knotId, script.title, how)
    }

    private suspend fun open(svc: AccessibilityService, s: Step.Open): Boolean {
        runCatching { svc.startActivity(Intent().setClassName(s.pkg, s.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
            .onFailure { return false }
        return waitFor(svc) { root -> find(root) { same(it, s.ready) } } != null
    }

    private suspend fun click(svc: AccessibilityService, text: String): Boolean {
        if (Guard.isFinal(text)) return false
        val node = waitFor(svc) { root -> button(root, text) } ?: return false
        bringIntoView(node)
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return (n ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    /** Types into the box that follows the label, a few letters at a time so you can see it happen. */
    private suspend fun type(svc: AccessibilityService, label: String, value: String): Boolean {
        val box = waitFor(svc) { root -> boxAfter(root, label) } ?: return false
        if (box.isPassword) return false
        bringIntoView(box)
        val chunk = maxOf(1, value.length / 10)
        var end = 0
        while (end < value.length) {
            end = minOf(value.length, end + chunk)
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value.substring(0, end)) }
            if (!box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
            delay(35)
        }
        return true
    }

    private suspend fun handOver(svc: AccessibilityService, ov: Overlay, s: Step.StopBefore): Boolean {
        val node = waitFor(svc) { root -> button(root, s.text) }
        node?.let { bringIntoView(it) }
        // right at the bottom edge it hides behind the navigation bar: scroll a little more
        node?.let { n ->
            val r0 = Rect().also(n::getBoundsInScreen)
            if (r0.bottom > svc.resources.displayMetrics.heightPixels * 0.82) {
                var p: AccessibilityNodeInfo? = n.parent
                while (p != null && !p.isScrollable) p = p.parent
                p?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                delay(300)
                n.refresh()
            }
        }
        delay(250)
        // the reader listens to no screen events, so cached positions go stale: ask again
        node?.refresh()
        val r = Rect().also { node?.getBoundsInScreen(it) }
        ov.done(s.say, if (node != null && !r.isEmpty) r else null)
        Log.i(TAG, "handed over before \"${s.text}\"")
        Lab.logAsync("agent", null, "Knot Agent", "stopped before \"${s.text}\" for you to check")
        return true
    }

    private suspend fun <T> waitFor(svc: AccessibilityService, look: (AccessibilityNodeInfo) -> T?): T? {
        val until = System.currentTimeMillis() + FIND_TIMEOUT_MS
        while (System.currentTimeMillis() < until) {
            svc.rootInActiveWindow?.let { root -> look(root)?.let { return it } }
            delay(150)
        }
        return null
    }

    private fun label(n: AccessibilityNodeInfo): String = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()

    private fun same(n: AccessibilityNodeInfo, text: String) = label(n).equals(text.trim(), ignoreCase = true)

    /** Every node, including ones scrolled off screen (a long form's last boxes). */
    private fun flat(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun go(n: AccessibilityNodeInfo?) {
            if (n == null) return
            out += n
            for (i in 0 until n.childCount) go(n.getChild(i))
        }
        go(root)
        return out
    }

    private fun find(root: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean) =
        flat(root).let { all -> all.firstOrNull { it.isVisibleToUser && match(it) } ?: all.firstOrNull(match) }

    /** Something you can press with this text (a button beats a screen title with the same words). */
    private fun button(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        val hits = flat(root).filter { same(it, text) }
        fun pressable(n: AccessibilityNodeInfo) = n.isClickable || n.isCheckable || n.className?.contains("Button") == true
        return hits.firstOrNull { pressable(it) && it.isVisibleToUser } ?: hits.firstOrNull(::pressable)
            ?: hits.firstOrNull { it.isVisibleToUser } ?: hits.firstOrNull()
    }

    /** Scrolls the form so the node is on screen, so you can see what Knot does to it. */
    private suspend fun bringIntoView(n: AccessibilityNodeInfo) {
        n.refresh()
        if (n.isVisibleToUser) return
        n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        delay(300)
        n.refresh()
    }

    /** The first editable box after a label (or the box whose hint is the label). */
    private fun boxAfter(root: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        val all = flat(root)
        all.firstOrNull { it.isEditable && it.hintText?.toString()?.trim().equals(label, true) }?.let { return it }
        val at = all.indexOfFirst { !it.isEditable && same(it, label) }
        if (at < 0) return null
        return all.drop(at + 1).firstOrNull { it.isEditable }
    }

    /** The floating card: what Knot is doing, with Stop and Take over. Drawn by the accessibility service, so no extra permission. */
    private class Overlay(private val svc: AccessibilityService, title: String, private val total: Int) {
        private val wm = svc.getSystemService(WindowManager::class.java)
        private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), svc.resources.displayMetrics).toInt()

        var onStop: () -> Unit = {}
        var onTakeOver: () -> Unit = {}

        private val stepText = TextView(svc).apply { setTextColor(Color.parseColor("#1A1A1A")); textSize = 15f }
        private val counter = TextView(svc).apply { setTextColor(Color.parseColor("#6B6B6B")); textSize = 12f }
        private val bar = ProgressBar(svc, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = total; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#C81E2C"))
        }
        private val stopBtn = button("Stop", filled = false) { onStop() }
        private val takeBtn = button("Take over", filled = true) { onTakeOver() }
        private val card = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(Color.WHITE); setStroke(dp(1), Color.parseColor("#E6E1DA")) }
            elevation = dp(8).toFloat()
            addView(TextView(svc).apply {
                text = "Knot Agent · $title"; setTextColor(Color.parseColor("#C81E2C")); textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            })
            addView(stepText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(bar, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(8) })
            addView(LinearLayout(svc).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(counter, LinearLayout.LayoutParams(0, -2, 1f))
                addView(stopBtn); addView(takeBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        private var outline: View? = null

        init {
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP; y = dp(44); horizontalMargin = 0.03f }
            runCatching { wm.addView(card, lp) }.onFailure { Log.w(TAG, "overlay failed: ${it.message}") }
        }

        fun step(i: Int, say: String) {
            stepText.text = say
            counter.text = "Step ${i + 1} of $total · nothing is sent"
            bar.progress = i + 1
        }

        fun done(say: String, target: Rect? = null) {
            stepText.text = say
            bar.progress = total
            counter.text = "Knot stops here. Every step is in Activity."
            stopBtn.visibility = View.GONE
            takeBtn.text = "Got it"
            takeBtn.setOnClickListener { remove() }
            target?.let { showOutline(it) }
        }

        private fun showOutline(r: Rect) {
            val v = View(svc).apply {
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setStroke(dp(3), Color.parseColor("#C81E2C")); setColor(Color.TRANSPARENT) }
            }
            val pad = dp(6)
            val lp = WindowManager.LayoutParams(
                r.width() + 2 * pad, r.height() + 2 * pad,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; x = r.left - pad; y = r.top - pad }
            runCatching { wm.addView(v, lp); outline = v }
        }

        fun remove() {
            runCatching { wm.removeView(card) }
            outline?.let { runCatching { wm.removeView(it) } }
            outline = null
        }

        private fun button(label: String, filled: Boolean, onClick: () -> Unit) = Button(svc, null, android.R.attr.borderlessButtonStyle).apply {
            text = label; isAllCaps = false; textSize = 14f
            setTextColor(if (filled) Color.WHITE else Color.parseColor("#C81E2C"))
            minHeight = 0; minimumHeight = 0; setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                if (filled) setColor(Color.parseColor("#C81E2C")) else { setColor(Color.TRANSPARENT); setStroke(dp(1), Color.parseColor("#C81E2C")) }
            }
            setOnClickListener { onClick() }
        }
    }
}
