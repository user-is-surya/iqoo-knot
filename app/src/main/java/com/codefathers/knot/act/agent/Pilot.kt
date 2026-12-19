package com.codefathers.knot.act.agent

import com.codefathers.knot.act.fill.FieldClassifier
import com.codefathers.knot.act.fill.FieldInfo
import com.codefathers.knot.act.fill.Profile
import com.codefathers.knot.act.fill.Slot

/** One thing on screen, as the pilot sees it (built from the accessibility tree). */
data class UiNode(
    val id: Int,
    val text: String = "",
    val hint: String = "",
    /** The plain text just before a box, when there is one. */
    val label: String = "",
    val viewId: String = "",
    val editable: Boolean = false,
    val clickable: Boolean = false,
    val password: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val inputType: Int = 0,
) {
    /** What a box asks for, the same way Knot Fill decides it. */
    val slot: Slot? get() = if (!editable) null else if (password) Slot.Blocked else
        FieldClassifier.classify(FieldInfo(idEntry = viewId.substringAfter('/').ifBlank { null }, hint = hint.ifBlank { null }, label = label.ifBlank { null }, inputType = inputType))
            // "name@domain.com" as the example: it wants an email
            ?: if (EXAMPLE_EMAIL.containsMatchIn(hint) || USER_ID.containsMatchIn(viewId)) Slot.Email else null

    /** A box counts as empty when it shows nothing, or only its own hint. */
    val empty: Boolean get() = editable && (text.isBlank() || text == hint)
    val words: String get() = text.ifBlank { hint }

    private companion object {
        val EXAMPLE_EMAIL = Regex("\\S@\\S+\\.\\S")
        // a login box named "username" / "login" takes the email on nearly every Indian service
        val USER_ID = Regex("(?i)(?:^|[/_.-])(?:username|user_?id|login(?:_?id)?|identifier|email_?or_?phone)$")
    }
}

enum class Goal(val verb: String) { SignUp("sign up"), LogIn("log in"), Cancel("cancel") }

/** The pilot's next move. */
sealed interface Move {
    val why: String
    data class Fill(val id: Int, val slot: Slot, val value: String, override val why: String) : Move
    data class Tap(val id: Int, override val why: String) : Move
    data class Scroll(override val why: String = "Looking further down") : Move
    /** Knot stops and points at [id]: an OTP, a password, a captcha, or a final button. */
    /** [leave]: wait until you've left this screen (a login), not just typed. [last]: the end of the walk. */
    data class YourTurn(override val why: String, val id: Int? = null, val leave: Boolean = false, val last: Boolean = false) : Move
    data class Done(override val why: String) : Move
}

/**
 * Decides the next step of a sign-up, log-in or cancel on any screen. Rules first (instant and
 * predictable); when they don't know, [prompt] asks Gemma and [parse] checks its answer.
 *
 * The hard lines live here and nowhere else:
 * - it only ever types values from your persona, never a password, OTP, PIN or card number;
 * - it never taps a final button (Create account, Pay, Confirm, Cancel subscription, Agree...).
 *   Those come back as [Move.YourTurn] with the button outlined;
 * - an entry button like "Sign up with email" is only tapped on a screen where you haven't
 *   typed anything yet, so nothing of yours is sent by it.
 */
object Pilot {

    fun next(screen: List<UiNode>, goal: Goal, persona: Profile, tapped: Set<String> = emptySet()): Move? {
        val all = screen.joinToString(" ") { "${it.text} ${it.hint} ${it.label}" }.lowercase()
        if (CAPTCHA.containsMatchIn(all)) return Move.YourTurn("Prove you're human here, then I'll carry on.")

        if (goal == Goal.Cancel) return cancelStep(screen, tapped)

        val boxes = screen.filter { it.editable }
        // 1. fill what's yours, top to bottom
        for (b in boxes) {
            if (!b.empty) continue
            val slot = b.slot ?: continue
            if (slot == Slot.Blocked) continue
            // the screen read lags right after typing: don't type the same thing twice
            if (filledKey(slot) in tapped) continue
            if (goal == Goal.LogIn && slot !in LOGIN_SLOTS) continue
            val value = valueFor(slot, persona, b) ?: continue
            return Move.Fill(b.id, slot, value, "Typing your ${slot.label}")
        }
        // 2. secrets are yours to type
        val secret = boxes.firstOrNull { it.empty && (it.slot == Slot.Blocked || OTP.containsMatchIn(it.words.lowercase())) }
            ?: if (OTP.containsMatchIn(all) && boxes.any { it.empty }) boxes.first { it.empty } else null
        if (secret != null) {
            val what = when {
                secret.password || PASSWORD.containsMatchIn(secret.words.lowercase()) -> "Type your password here. Knot never sees or keeps it."
                OTP.containsMatchIn("${secret.words} $all".lowercase()) -> "Type the OTP you got. Knot never reads or types OTPs."
                else -> "This one's yours to fill: ${secret.words.ifBlank { "the highlighted box" }}."
            }
            return Move.YourTurn(what, secret.id)
        }
        // 3. a terms box to tick is your call
        screen.firstOrNull { it.checkable && !it.checked && TERMS.containsMatchIn(it.words.lowercase()) }?.let {
            return Move.YourTurn("Read and tick this yourself if you agree.", it.id)
        }
        val buttons = screen.filter { it.clickable && !it.editable && !it.checkable && it.words.isNotBlank() }
        // a box Knot just typed into counts even if the screen read still shows it empty
        val typed = boxes.any { !it.empty || it.slot?.let { sl -> filledKey(sl) in tapped } == true }
        // 4. a final button: point at it and stop
        if (typed) {
            // "Sign up with phone number" / "with Google" is another way in, never the form's last button
            // on a log-in page "Sign up" is the way out, and on a sign-up page "Log in" is: neither is this form's button
            val away = if (goal == Goal.LogIn) SIGNUP_ENTRY else LOGIN_ENTRY
            val buttons = buttons.filterNot { b -> val w = b.words.lowercase()
                ALT_ROUTE.containsMatchIn(w) || SOCIAL.containsMatchIn(w) || away.any { it.containsMatchIn(w) } && !NEXT.matches(w.trim()) }
            buttons.firstOrNull { isFinal(it.words) }?.let { return Move.YourTurn("All filled. Check it and press \"${it.words}\" yourself.", it.id) }
            buttons.firstOrNull { NEXT.matches(it.words.trim().lowercase()) && it.key() !in tapped }?.let { return Move.Tap(it.id, "Going to the next step") }
            // the rest of the form (and its final button) is further down
            if (SCROLL_KEY !in tapped) return Move.Scroll("Looking further down the form")
            return null
        }
        // 5. an untouched screen: find the way in
        val entry = if (goal == Goal.SignUp) SIGNUP_ENTRY else LOGIN_ENTRY
        for (rx in entry) buttons.firstOrNull { rx.containsMatchIn(it.words.lowercase()) && !SOCIAL.containsMatchIn(it.words.lowercase()) && it.key() !in tapped }
            ?.let { return Move.Tap(it.id, "Opening \"${it.words}\"") }
        if (boxes.isEmpty() && DONE_WORDS.containsMatchIn(all)) return Move.Done("Looks like you're in.")
        return null
    }

    private fun cancelStep(screen: List<UiNode>, tapped: Set<String>): Move? {
        val all = screen.joinToString(" ") { it.words }.lowercase()
        // cancelling never needs typing: a box on screen means a login (or a search) stands in the way
        if (screen.any { it.editable } && !NO_SUBS.containsMatchIn(all))
            return Move.YourTurn("Log in here first. I'll carry on to the cancel button after.", leave = true)
        if (NO_SUBS.containsMatchIn(all) && screen.none { CANCEL_FINAL.containsMatchIn(it.words.lowercase()) })
            return Move.Done("Nothing to cancel here: no subscription on this account. If you pay for it somewhere else (the website, your UPI autopay), cancel it there.")
        val buttons = screen.filter { it.clickable && it.words.isNotBlank() }
        buttons.firstOrNull { CANCEL_FINAL.containsMatchIn(it.words.lowercase()) }
            ?.let { return Move.YourTurn("Here it is. Press \"${it.words}\" yourself if you want out.", it.id, last = true) }
        for (rx in CANCEL_PATH) buttons.firstOrNull { rx.containsMatchIn(it.words.lowercase()) && it.key() !in tapped && !isFinal(it.words) }
            ?.let { return Move.Tap(it.id, "Opening \"${it.words}\"") }
        return null
    }

    fun isFinal(words: String): Boolean {
        val w = words.lowercase().trim()
        if (NEXT.matches(w)) return false
        return Guard.isFinal(w) || FINAL_MORE.containsMatchIn(w)
    }

    fun valueFor(slot: Slot, p: Profile, box: UiNode): String? {
        val raw = p.value(slot) ?: return null
        return when (slot) {
            Slot.Phone -> if (TEN.containsMatchIn("${box.hint} ${box.label}".lowercase()) || !raw.trim().startsWith("+")) Profile.tenDigits(raw) else raw
            else -> raw
        }
    }

    /** The words Gemma is shown: numbered, short, secrets never included. */
    fun describe(screen: List<UiNode>, limit: Int = 60): String = screen.take(limit).joinToString("\n") { n ->
        val kind = when { n.editable -> "box"; n.checkable -> if (n.checked) "ticked" else "tickbox"; n.clickable -> "button"; else -> "text" }
        val shown = when {
            n.editable && (n.password || n.slot == Slot.Blocked) -> "(secret)"
            n.editable -> if (n.empty) "(empty)" else "(filled)"
            else -> ""
        }
        val secret = n.editable && (n.password || n.slot == Slot.Blocked)
        val words = if (secret) n.hint.ifBlank { n.label } else if (n.editable) n.hint.ifBlank { n.label.ifBlank { n.words } } else n.words
        "[${n.id}] $kind \"${words.take(60)}\" ${if (n.editable && n.label.isNotBlank()) "label \"${n.label.take(40)}\" " else ""}$shown".trim()
    }

    fun prompt(goal: Goal, app: String): String =
        "You help a person ${goal.verb} on $app. You see the screen as a numbered list. Reply with ONE JSON object only:\n" +
            "{\"tap\": N} to press button N that moves towards ${goal.verb} (like Next, Continue, Sign up with email, Account, Manage),\n" +
            "{\"scroll\": true} if the way forward is further down,\n" +
            "{\"your_turn\": \"why\"} if the person must do this step (password, OTP, captcha, payment, agreeing, or anything final).\n" +
            "Never pick Google, Facebook or Apple sign-in. Never pick pay, buy, confirm, delete, or a final create/cancel button."

    /** Gemma's reply, checked: a tap must land on a real, non-final, untried button. */
    fun parse(reply: String?, screen: List<UiNode>, tapped: Set<String>): Move? {
        val r = reply?.trim() ?: return null
        Regex("\"tap\"\\s*:\\s*(\\d+)").find(r)?.let { m ->
            val n = screen.firstOrNull { it.id == m.groupValues[1].toInt() } ?: return null
            if (!n.clickable || n.editable || isFinal(n.words) || SOCIAL.containsMatchIn(n.words.lowercase()) || n.key() in tapped) return null
            // long labels are usually app or browser furniture ("Signed in as ... Opens settings"), not a step
            if (n.words.length > 40 || FURNITURE.containsMatchIn(n.words.lowercase())) return null
            return Move.Tap(n.id, "Opening \"${n.words}\"")
        }
        if (Regex("\"scroll\"\\s*:\\s*true").containsMatchIn(r)) return Move.Scroll()
        Regex("\"your_turn\"\\s*:\\s*\"([^\"]{0,120})\"").find(r)?.let { return Move.YourTurn(it.groupValues[1].ifBlank { "Your turn here." }) }
        return null
    }

    /** A screen's shape, to notice when it changes (your turn is over) or doesn't (we're stuck). */
    fun signature(screen: List<UiNode>): String =
        screen.filter { it.clickable || it.editable }.joinToString("|") { "${if (it.editable) "e" else "b"}:${if (it.editable) it.hint + it.label else it.words}" }.hashCode().toString()

    fun UiNode.key() = words.lowercase().trim()

    /** The shape plus what's filled and ticked: changes when you type a password or tick a box. */
    fun state(screen: List<UiNode>): String =
        signature(screen) + "/" + screen.filter { it.editable || it.checkable }.joinToString("") { if (it.editable) (if (it.empty) "0" else "1") else (if (it.checked) "x" else "o") }

    fun filledKey(slot: Slot) = "slot:${slot.name}"

    /** Set by the runner when a scroll didn't move the screen: stop offering to scroll. */
    const val SCROLL_KEY = "scroll:end"

    private fun rx(vararg p: String) = p.map { Regex(it) }

    private val LOGIN_SLOTS = setOf(Slot.Email, Slot.Phone)
    private val CAPTCHA = Regex("captcha|i'?m not a robot|verify (?:you are|you're) (?:a )?human|security check|puzzle")
    private val OTP = Regex("\\botp\\b|one.?time|verification code|enter (?:the )?code|code (?:sent|we sent)|6.digit|4.digit|verify (?:your )?(?:number|email)")
    private val PASSWORD = Regex("password|passcode|\\bpin\\b|mpin")
    private val TERMS = Regex("agree|terms|privacy|consent|accept|i have read")
    private val TEN = Regex("10.?digit|mobile")
    private val ALT_ROUTE = Regex("\\bwith (?:your )?(?:phone|mobile|email|e-mail|google|apple|facebook|microsoft|otp)|\\binstead\\b|another way|other options")
    private val NEXT = Regex("next|continue|proceed|go|done|ok|okay|skip|not now|later|maybe later|no thanks|close|got it|›|>|→")
    private val FINAL_MORE = Regex("\\b(create|start (?:my |your )?(?:free )?trial|try (?:it )?free|subscribe|get premium|join now|verify|place|order|claim|redeem|purchase|upgrade|start membership|start plan)\\b")
    private val SOCIAL = Regex("google|facebook|apple|truecaller|microsoft|x\\.com|twitter")
    private val SIGNUP_ENTRY = rx(
        "sign ?up with (?:e-?mail|phone|mobile)", "continue with (?:e-?mail|phone|mobile)", "use (?:e-?mail|phone|mobile)",
        "^sign ?up(?: free| for free| now)?$", "^create (?:an? |your )?(?:amazon |new )?account$", "^register(?: now)?$",
        "new (?:user|customer|to)", "^get started$", "^join(?: free| now)?$", "^start here", "^sign in or sign up$", "^login or sign ?up$",
    )
    private val ALREADY = Regex("already (?:linked|registered|in use|exists|taken|have an account)|account already exists|is already (?:registered|in use|taken)|email (?:is )?taken", RegexOption.IGNORE_CASE)

    /** Sign-up found the email already has an account: the way to log in instead, if the page shows one. */
    fun alreadyHasAccount(screen: List<UiNode>): Boolean = screen.any { ALREADY.containsMatchIn("${it.text} ${it.label}") }
    fun logInButton(screen: List<UiNode>): UiNode? =
        screen.filter { it.clickable && !it.editable }.firstOrNull { b -> LOGIN_ENTRY.any { it.containsMatchIn(b.words.lowercase()) } && !SOCIAL.containsMatchIn(b.words.lowercase()) }

    private val LOGIN_ENTRY = rx(
        "^log ?in$", "^sign ?in$", "already have an account", "i have an account", "log ?in with (?:e-?mail|phone|password)",
        "continue with (?:e-?mail|phone|mobile)", "use (?:e-?mail|phone)", "sign in or sign up", "login or sign ?up",
    )
    private val CANCEL_FINAL = Regex("cancel (?:subscription|membership|plan|trial|premium|auto.?renew|my plan|my membership)|end (?:membership|subscription|trial)|turn off auto.?renew|stop (?:subscription|membership)|finish cancel")
    private val CANCEL_PATH = rx(
        "manage (?:subscription|membership|plan)", "^subscriptions?$", "^membership", "^your (?:plan|membership|subscription)", "^plan", "^payments? (?:and|&) subscriptions",
        "^account$", "^your account$", "^my account$", "^profile$", "^settings$", "^manage$", "prime", "^premium",
    )
    private val FURNITURE = Regex("settings|homepage|home page|new tab|bookmark|tabs|menu|more options|navigate up|share|translate|download|signed in as|switch account")
    private val NO_SUBS = Regex("discover subscriptions|no (?:active )?subscriptions|you (?:don'?t|do not) have any (?:active )?subscriptions|no active plan|you'?re not subscribed")
    private val DONE_WORDS = Regex("welcome|you'?re in|account (?:is )?created|home|for you|search|library|your orders")
}
