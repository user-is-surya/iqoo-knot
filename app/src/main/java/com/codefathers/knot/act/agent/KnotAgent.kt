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


    // ---------------------------------------------------------------- the pilot: any app, any screen

    /** What the pilot is doing right now, for the Sign me up screen. */
    @Volatile var pilotNote: String = ""
        private set

    /**
     * Signs you up, logs you in, or walks you to a cancel button, on any app or site. Each step
     * the screen is read again and [Pilot] picks the move; Gemma helps when the rules don't know.
     * Your turn (OTP, password, captcha, a final button) outlines the spot and waits for the
     * screen to change, then carries on by itself.
     */
    fun pilot(
        context: Context,
        goal: Goal,
        appName: String,
        persona: com.codefathers.knot.act.fill.Profile,
        pkg: String?,
        url: String?,
        /** Open this exact screen (package to class) instead, for our own Demo Shop. */
        component: Pair<String, String>? = null,
        onFinish: (finished: Boolean) -> Unit = {},
    ) {
        val svc = KnotReaderService.active
        if (svc == null) {
            Toast.makeText(context, "Turn on Knot screen reading first (Settings → Set up).", Toast.LENGTH_LONG).show()
            return
        }
        // signing up or in with an empty profile would open the app and then do nothing: say so instead
        if (goal != Goal.Cancel && component == null && (persona.name.isBlank() || persona.email.isBlank())) {
            Toast.makeText(context, "Add your name and email in Settings > Knot Fill first, so Knot has something to fill in.", Toast.LENGTH_LONG).show()
            onFinish(false)
            return
        }
        job?.cancel(); overlay?.remove()
        val title = "${goal.verb.replaceFirstChar { it.uppercase() }} · $appName" + if (goal != Goal.Cancel) " as ${persona.label}" else ""
        val ov = Overlay(svc, title, 0).also { overlay = it }
        ov.onStop = { stopPilot(title, "stopped"); onFinish(false) }
        ov.onTakeOver = { stopPilot(title, "taken over"); onFinish(false) }
        Lab.logAsync("agent", null, title, "started")
        val app = context.applicationContext
        if (com.codefathers.knot.understand.llm.Gemma.available(app)) com.codefathers.knot.understand.llm.Gemma.warmUp(app)
        job = scope.launch {
            try {
                ov.step(0, "Opening $appName")
                if (!openTarget(svc, pkg, url, component)) { ov.done("Couldn't open $appName."); onFinish(false); return@launch }
                delay(1800)
                val tapped = HashSet<String>()
                // sign-up turns into log-in when the email already has an account
                var goal = goal; var switched = false
                var lastSig = ""; var stuck = 0; var handedFinal = false; var steps = 0
                // only a tap or scroll that changed nothing counts as stuck (typing doesn't change the screen's shape)
                var lastMoved = false
                // a typed box or a pressed button: without one, "done" means you were already in and no account was made
                var acted = false
                while (steps < MAX_PILOT_STEPS) {
                    val (nodes, targets) = snapshot(svc)
                    if (nodes.isEmpty()) { delay(500); steps++; continue }
                    val sig = Pilot.signature(nodes)
                    stuck = if (sig == lastSig && lastMoved) stuck + 1 else if (sig != lastSig) 0 else stuck
                    lastSig = sig
                    if (goal == Goal.SignUp && Pilot.alreadyHasAccount(nodes)) {
                        goal = Goal.LogIn; switched = true; tapped.removeAll { !it.startsWith("slot:") }
                        Log.i(TAG, "pilot: account exists, logging in instead")
                        Lab.logAsync("agent", null, title, "account exists, logging in instead")
                        Pilot.logInButton(nodes)?.let { b -> targets[b.id]?.let { press(it) } }
                        ov.step(steps, "You already have an account. Logging you in instead.")
                        steps++; delay(2500); continue
                    }
                    var move: Move? = if (stuck >= 2) null else Pilot.next(nodes, goal, persona, tapped)
                    if (move == null && handedFinal && nodes.none { it.editable }) move = Move.Done(if (goal == Goal.Cancel) "Done. I'll keep the knot till you tell me it's cancelled." else "You're in.")
                    if (move == null) move = askGemma(app, goal, appName, nodes, tapped)
                    if (move == null) move = Move.YourTurn("I'm not sure what's next here. Do this step and I'll carry on.")
                    lastMoved = move is Move.Tap || move is Move.Scroll
                    pilotNote = move.why
                    ov.step(steps, move.why)
                    Log.i(TAG, "pilot ${goal.name} step ${steps + 1}: ${move.javaClass.simpleName} ${move.why} | boxes " +
                        nodes.filter { it.editable }.joinToString { "${it.slot ?: "?"}${if (it.empty) "" else "*"}" } + " | ${nodes.size} nodes")
                    when (move) {
                        is Move.Fill -> {
                            val box = targets[move.id]
                            tapped += Pilot.filledKey(move.slot); acted = true
                            if (box != null && !box.isPassword && typeInto(box, move.value)) Lab.logAsync("agent", null, title, "typed your ${move.slot.label}")
                        }
                        is Move.Tap -> {
                            val n = targets[move.id]
                            tapped += nodes.first { it.id == move.id }.words.lowercase().trim()
                            if (n != null && !Pilot.isFinal(nodes.first { it.id == move.id }.words)) {
                                press(n); acted = true; Lab.logAsync("agent", null, title, move.why)
                            }
                            delay(900)
                        }
                        is Move.Scroll -> {
                            scrollForward(svc); delay(600)
                            if (Pilot.signature(snapshot(svc).first) == sig) tapped += Pilot.SCROLL_KEY
                        }
                        is Move.YourTurn -> {
                            val target = move.id?.let { targets[it] }
                            val r = Rect().also { target?.getBoundsInScreen(it) }
                            handedFinal = handedFinal || (target != null && Pilot.isFinal(nodes.first { it.id == move.id }.words)) ||
                                (goal == Goal.Cancel && move.last)
                            Lab.logAsync("agent", null, title, "your turn: ${move.why}")
                            val carried = waitForYou(svc, ov, move.why, if (!r.isEmpty) r else null, Pilot.state(nodes), move.leave)
                            if (!carried) { stopPilot(title, "left with you"); onFinish(false); return@launch }
                            acted = true
                            tapped.removeAll { !it.startsWith("slot:") }; stuck = 0; lastSig = ""
                            if (goal == Goal.Cancel && move.last) {
                                ov.done("Over to you. Tell me in Knot if it's cancelled and I'll untie the knot.")
                                onFinish(true); return@launch
                            }
                        }
                        is Move.Done -> {
                            val already = !acted && goal == Goal.SignUp
                            val why = if (already) "You're already signed in on $appName, so there's no new account and no trial to tie." else move.why
                            Lab.logAsync("agent", null, title, "done: $why")
                            // the card might sit behind the other app's own screens: say it as a toast too
                            if (already) android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(app, why, Toast.LENGTH_LONG).show() }
                            // "nothing to cancel" or "already in" isn't a finish: no trial knot, no "did you cancel?"
                            ov.done(why); onFinish(acted && !switched && !(goal == Goal.Cancel && !handedFinal)); return@launch
                        }
                    }
                    steps++
                    delay(STEP_PAUSE_MS)
                }
                ov.done("That took too many steps. Carry on yourself from here.")
                onFinish(false)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                Log.w(TAG, "pilot crashed: ${t.javaClass.simpleName}: ${t.message}")
                ov.done("Something went wrong. Carry on yourself.")
                onFinish(false)
            }
        }
    }

    private const val MAX_PILOT_STEPS = 40
    private val BROWSERS = setOf(
        "com.android.chrome", "com.chrome.beta", "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.microsoft.emmx",
        "com.brave.browser", "com.opera.browser", "com.vivo.browser", "com.heytap.browser", "com.mi.globalbrowser",
    )
    private const val YOUR_TURN_MS = 5 * 60_000L

    private fun stopPilot(title: String, how: String) {
        job?.cancel(); overlay?.remove(); overlay = null; pilotNote = ""
        Log.i(TAG, "pilot $how: $title")
        Lab.logAsync("agent", null, title, how)
    }

    private fun openTarget(svc: AccessibilityService, pkg: String?, url: String?, component: Pair<String, String>? = null): Boolean {
        component?.let { (p, c) -> return runCatching { svc.startActivity(Intent().setClassName(p, c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); true }.getOrDefault(false) }
        val launch = pkg?.let { svc.packageManager.getLaunchIntentForPackage(it) }
        val intent = launch ?: url?.let { Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)).also { v -> browser(svc)?.let(v::setPackage) } } ?: return false
        return runCatching { svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }

    /** The default browser, so a web link isn't taken over by an app that's signed in to someone else. */
    private fun browser(ctx: Context): String? {
        val pm = ctx.packageManager
        val probe = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val def = pm.resolveActivity(probe, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        if (def != null && def != "android" && !def.contains("resolver")) return def
        return pm.queryIntentActivities(probe, 0).map { it.activityInfo.packageName }.firstOrNull { b -> BROWSERS.any { b.startsWith(it) } }
    }

    private suspend fun askGemma(app: Context, goal: Goal, appName: String, nodes: List<UiNode>, tapped: Set<String>): Move? {
        if (!com.codefathers.knot.understand.llm.Gemma.available(app)) return null
        val reply = kotlinx.coroutines.withTimeoutOrNull(30_000) {
            com.codefathers.knot.understand.llm.Gemma.answer(app, Pilot.prompt(goal, appName), Pilot.describe(nodes), maxTokens = 40)
        }
        Log.i(TAG, "pilot asked gemma: ${reply?.take(80)}")
        return Pilot.parse(reply, nodes, tapped)
    }

    /** Waits for you: the screen changes (you pressed or typed), or you tap Carry on. */
    private suspend fun waitForYou(svc: AccessibilityService, ov: Overlay, say: String, target: Rect?, sig: String, leave: Boolean = false): Boolean {
        var carry = false; var stop = false
        ov.turn(say, target, onCarry = { carry = true }, onStop = { stop = true })
        val until = System.currentTimeMillis() + YOUR_TURN_MS
        var changedAt = 0L
        val startPkg = svc.rootInActiveWindow?.packageName?.toString()
        while (System.currentTimeMillis() < until && !stop) {
            if (carry) { ov.clearTurn(); return true }
            delay(700)
            // you went to another app (or home): the red outline would sit on top of it, so hide it till you're back
            val pkg = svc.rootInActiveWindow?.packageName?.toString()
            ov.outlineShown(pkg == null || startPkg == null || pkg == startPkg)
            val now = snapshot(svc).first
            // a login: wait till its boxes are gone, so a page that's still loading doesn't count as you being done
            val moved = if (leave) now.isNotEmpty() && now.none { it.editable } else now.isNotEmpty() && Pilot.state(now) != sig
            if (moved) {
                // let you finish typing a whole OTP before Knot moves
                if (changedAt == 0L) changedAt = System.currentTimeMillis()
                if (System.currentTimeMillis() - changedAt > 1500) { ov.clearTurn(); return true }
            } else changedAt = 0L
        }
        return false
    }

    private fun press(node: AccessibilityNodeInfo) {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        (n ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private suspend fun typeInto(box: AccessibilityNodeInfo, value: String): Boolean {
        bringIntoView(box)
        box.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        // web pages (React and co) drop text set from outside: paste it like a keyboard would, then clear the clipboard
        if (box.packageName?.toString() in BROWSERS) {
            box.performAction(AccessibilityNodeInfo.ACTION_CLICK); delay(250)
            box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "") })
            val clip = com.codefathers.knot.KnotApp.instance.getSystemService(android.content.ClipboardManager::class.java)
            clip?.setPrimaryClip(android.content.ClipData.newPlainText("knot", value))
            val pasted = box.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            delay(300)
            runCatching { if (android.os.Build.VERSION.SDK_INT >= 28) clip?.clearPrimaryClip() }
            if (pasted) return true
        }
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

    private fun scrollForward(svc: AccessibilityService) {
        val root = svc.rootInActiveWindow ?: return
        flat(root).firstOrNull { it.isScrollable && it.isVisibleToUser }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }

    /**
     * The screen as the pilot sees it: boxes, buttons, tick boxes and text, top to bottom.
     * A button whose words sit in a child view is reported once, with the button as the target.
     */
    private fun snapshot(svc: AccessibilityService): Pair<List<UiNode>, Map<Int, AccessibilityNodeInfo>> {
        val root = svc.rootInActiveWindow ?: return emptyList<UiNode>() to emptyMap()
        if (root.packageName == svc.packageName) return emptyList<UiNode>() to emptyMap()
        val out = ArrayList<UiNode>(); val targets = HashMap<Int, AccessibilityNodeInfo>()
        val claimed = HashSet<AccessibilityNodeInfo>()
        var lastText = ""
        // in a browser, only the page counts: never the address bar, tabs or the browser's own menus
        val all = flat(root)
        val browser = root.packageName?.toString() in BROWSERS
        val page = if (browser) all.firstOrNull { it.className?.contains("WebView") == true }?.let { flat(it) } else null
        // a browser still loading has no page yet: wait, never read its address bar as a form
        if (browser && page == null) return emptyList<UiNode>() to emptyMap()
        for (n in page ?: all) {
            if (!n.isVisibleToUser) continue
            val own = label(n)
            val hint = n.hintText?.toString()?.trim().orEmpty()
            when {
                n.isEditable -> {
                    out += UiNode(out.size, text = n.text?.toString()?.trim().orEmpty(), hint = hint, label = lastText,
                        viewId = n.viewIdResourceName.orEmpty(), editable = true, password = n.isPassword, inputType = n.inputType)
                    targets[out.size - 1] = n
                }
                n.isCheckable -> {
                    val words = own.ifBlank { childText(n) }
                    out += UiNode(out.size, text = words, checkable = true, checked = n.isChecked, clickable = true)
                    targets[out.size - 1] = n; claimed += n
                }
                n.isClickable -> {
                    val words = own.ifBlank { childText(n) }
                    // a clickable wrapper around a whole page (React's __next) isn't a button: skip it, keep its labels
                    if (words.isBlank() || words.length > 60) continue
                    // a web page's <label> is clickable (it focuses its box) but it still names the box under it
                    if (n.className?.contains("Button") != true && words.length <= 40) lastText = words.take(80)
                    out += UiNode(out.size, text = words, clickable = true, viewId = n.viewIdResourceName.orEmpty())
                    targets[out.size - 1] = n; claimed += n
                }
                own.isNotBlank() -> {
                    if (generateSequence(n.parent) { it.parent }.take(4).any { it in claimed }) continue
                    lastText = own.take(80)
                    out += UiNode(out.size, text = own.take(120))
                    targets[out.size - 1] = n
                }
            }
            if (out.size >= 90) break
        }
        return out to targets
    }

    private fun childText(n: AccessibilityNodeInfo): String {
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            label(c).takeIf { it.isNotBlank() }?.let { return it }
            childText(c).takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    /** The floating card: what Knot is doing, with Stop and Take over. Drawn by the accessibility service, so no extra permission. */


    private class Overlay(private val svc: AccessibilityService, title: String, private val total: Int) {
        private val wm = svc.getSystemService(WindowManager::class.java)
        private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), svc.resources.displayMetrics).toInt()

        var onStop: () -> Unit = {}
        var onTakeOver: () -> Unit = {}

        // ink card in brand type: it has to stand out on any app, white pages included
        private val body = runCatching { androidx.core.content.res.ResourcesCompat.getFont(svc, com.codefathers.knot.R.font.instrument_sans) }.getOrNull() ?: Typeface.DEFAULT
        private val bodyBold = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(body, 600, false) else Typeface.DEFAULT_BOLD
        private val stepText = TextView(svc).apply { setTextColor(Color.parseColor(INK_TEXT)); textSize = 16f; typeface = bodyBold }
        private val counter = TextView(svc).apply { setTextColor(Color.parseColor(INK_MUTED)); textSize = 12.5f; typeface = body }
        private val bar = ProgressBar(svc, null, android.R.attr.progressBarStyleHorizontal).apply {
            if (total > 0) { max = total; progress = 0 } else isIndeterminate = true
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#F2676E"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#4A433B"))
        }
        private val stopBtn = button("Stop", filled = false) { onStop() }
        private val takeBtn = button("Take over", filled = true) { onTakeOver() }
        private val card = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            background = inkCard()
            elevation = dp(10).toFloat()
            addView(TextView(svc).apply {
                text = "Knot Agent · $title"; setTextColor(Color.parseColor("#F2676E")); textSize = 12.5f; typeface = bodyBold
            })
            addView(stepText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(bar, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(8) })
            addView(LinearLayout(svc).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(counter, LinearLayout.LayoutParams(0, -2, 1f))
                addView(stopBtn); addView(takeBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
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
            counter.text = if (total > 0) "Step ${i + 1} of $total · nothing is sent" else "Step ${i + 1} · on this phone, nothing final is pressed"
            if (total > 0) bar.progress = i + 1
        }

        /** "Your turn": a saffron pill, the spot outlined, and Carry on for when the screen doesn't change. */
        fun turn(say: String, target: Rect?, onCarry: () -> Unit, onStop: () -> Unit) {
            stepText.text = say
            counter.text = "Your turn · Knot waits and carries on after"
            card.background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.parseColor("#FDEBC6")); setStroke(dp(2), Color.parseColor("#F2A51A")) }
            stepText.setTextColor(Color.parseColor("#1C1814")); counter.setTextColor(Color.parseColor("#4F3200"))
            stopBtn.setTextColor(Color.parseColor("#1C1814")); (stopBtn.background as? GradientDrawable)?.setStroke(dp(1), Color.parseColor("#8F5400"))
            takeBtn.text = "Carry on"
            takeBtn.setOnClickListener { onCarry() }
            stopBtn.setOnClickListener { onStop(); this@Overlay.onStop() }
            target?.let { showOutline(it) }
        }

        fun clearTurn() {
            card.background = inkCard()
            stepText.setTextColor(Color.parseColor(INK_TEXT)); counter.setTextColor(Color.parseColor(INK_MUTED))
            stopBtn.setTextColor(Color.parseColor(INK_TEXT)); (stopBtn.background as? GradientDrawable)?.setStroke(dp(1), Color.parseColor("#6E655B"))
            takeBtn.text = "Take over"
            takeBtn.setOnClickListener { onTakeOver() }
            stopBtn.setOnClickListener { onStop() }
            outline?.let { runCatching { wm.removeView(it) } }
            outline = null
        }

        fun done(say: String, target: Rect? = null) {
            stepText.text = say
            if (total > 0) bar.progress = total else { bar.isIndeterminate = false; bar.max = 1; bar.progress = 1 }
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

        fun outlineShown(show: Boolean) {
            outline?.visibility = if (show) View.VISIBLE else View.GONE
        }

        fun remove() {
            runCatching { wm.removeView(card) }
            outline?.let { runCatching { wm.removeView(it) } }
            outline = null
        }

        private fun inkCard() = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(Color.parseColor("#1C1814")); setStroke(dp(1), Color.parseColor("#38322C")) }

        // 48 dp tall with 12 dp between them, so Stop and Take over are never hit by accident
        private fun button(label: String, filled: Boolean, onClick: () -> Unit) = Button(svc, null, android.R.attr.borderlessButtonStyle).apply {
            text = label; isAllCaps = false; textSize = 15f; typeface = bodyBold
            setTextColor(if (filled) Color.WHITE else Color.parseColor(INK_TEXT))
            minHeight = dp(48); minimumHeight = dp(48); minWidth = dp(88); minimumWidth = dp(88); setPadding(dp(18), dp(8), dp(18), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                if (filled) setColor(Color.parseColor("#C42734")) else { setColor(Color.TRANSPARENT); setStroke(dp(1), Color.parseColor("#6E655B")) }
            }
            setOnClickListener { onClick() }
        }
    }
}

private const val INK_TEXT = "#F4EFE8"
private const val INK_MUTED = "#B4ABA0"
