package com.codefathers.knot.act.agent

/**
 * Knot Agent works from short, reviewed scripts rather than free-roaming: each step says what
 * it does in plain words, and the last step always hands the final button to you.
 */
sealed class Step(val say: String) {
    /** Open an app screen ([pkg]/[cls]) and wait until [ready] shows. */
    class Open(val pkg: String, val cls: String, val ready: String, say: String) : Step(say)
    /** Tap a button or link with this text. Never a final button (see [Guard]). */
    class Tap(val text: String, say: String) : Step(say)
    /** Pick a choice (radio button, chip, list row) with this text. */
    class Pick(val text: String, say: String) : Step(say)
    /** Type into the box under or beside this label. */
    class Type(val label: String, val value: String, say: String) : Step(say)
    /** The end: point at this button and let the user check and tap it. */
    class StopBefore(val text: String, say: String) : Step(say)
}

data class AgentScript(
    /** What the whole job is, e.g. "Refund request in Demo Shop". */
    val title: String,
    val steps: List<Step>,
    val knotId: Long? = null,
)

/** The buttons Knot never presses for you. */
object Guard {
    private val FINAL = Regex(
        "(?i)\\b(submit|send|pay|paying|confirm|delete|remove|place order|buy|checkout|check out|sign up|register|" +
            "create account|transfer|withdraw|book now|proceed to pay|agree|accept|unsubscribe|cancel order|log ?out)\\b",
    )

    fun isFinal(text: String): Boolean = FINAL.containsMatchIn(text)

    /** A script is only run if no tap or pick in it lands on a final button. */
    fun check(script: AgentScript): String? = script.steps.firstNotNullOfOrNull { s ->
        when (s) {
            is Step.Tap -> s.text.takeIf(::isFinal)?.let { "won't tap \"$it\"" }
            is Step.Pick -> s.text.takeIf(::isFinal)?.let { "won't pick \"$it\"" }
            else -> null
        }
    } ?: if (script.steps.lastOrNull() !is Step.StopBefore) "a script must end by handing over" else null
}

/** The two scripted jobs for Round 2, both on the Demo Shop app. */
object Scripts {
    const val SHOP = "com.codefathers.knotdemo"

    fun refundRequest(knotId: Long?, order: String, amount: String?, initiated: String?, promisedBy: String?): AgentScript {
        val details = buildString {
            append("My refund")
            amount?.let { append(" of ₹$it") }
            append(" for order $order")
            initiated?.let { append(" was initiated on $it") }
            promisedBy?.let { append(" and was promised by $it") }
            append(". It hasn't reached my account yet. Please check and tell me when it will be credited.")
        }
        return AgentScript(
            "Refund request in Demo Shop",
            buildList {
                add(Step.Open(SHOP, "$SHOP.HelpActivity", "What went wrong?", "Opening Demo Shop help"))
                add(Step.Pick("Refund not received", "Choosing \"Refund not received\""))
                add(Step.Tap("Next", "Going to the details"))
                add(Step.Type("Order ID", order, "Typing the order ID"))
                amount?.let { add(Step.Type("Refund amount (₹)", it, "Typing the amount")) }
                initiated?.let { add(Step.Type("When was the refund initiated?", it, "Typing when it was initiated")) }
                add(Step.Type("Tell us more", details, "Writing what happened"))
                add(Step.StopBefore("Submit request", "Ready. Check it, then tap Submit request yourself."))
            },
            knotId,
        )
    }

    fun signUp(fields: List<Pair<String, String>>): AgentScript = AgentScript(
        "Sign-up form in Demo Shop",
        buildList {
            add(Step.Open(SHOP, "$SHOP.SignUpActivity", "Create your Demo Shop account", "Opening the sign-up form"))
            for ((label, value) in fields) add(Step.Type(label, value, "Typing your ${label.substringBefore(" (").lowercase()}"))
            add(Step.StopBefore("Create account", "Filled. The password and \"I agree\" are yours: check, then tap Create account."))
        },
    )
}
