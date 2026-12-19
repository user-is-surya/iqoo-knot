package com.codefathers.knot.promise

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The escalation ladder for a promise made to the user that's running late: a polite nudge on
 * the day, a firmer one quoting their promise after 3 days, and after 7 days a consumer
 * complaint ready to file. Drafts only: the user sends them.
 */
object FollowUp {
    enum class Step(val label: String) { Polite("A polite nudge"), Firm("A firmer follow-up"), Complaint("A consumer complaint") }

    private val COMPANY_TYPES = setOf(CardType.Refund, CardType.Delivery, CardType.Callback, CardType.Warranty)

    fun daysLate(k: Knot, today: LocalDate = LocalDate.now()): Long? {
        val due = k.dueAt ?: return null
        val d = ChronoUnit.DAYS.between(localOf(due).toLocalDate(), today)
        return d.takeIf { it >= 0 && (it > 0 || System.currentTimeMillis() > due) }
    }

    fun step(k: Knot, today: LocalDate = LocalDate.now()): Step? {
        if (k.status != Status.Open || k.direction != Direction.OwedToYou) return null
        val late = daysLate(k, today) ?: return null
        return when {
            late >= 7 && k.type in COMPANY_TYPES -> Step.Complaint
            late >= 3 -> Step.Firm
            else -> Step.Polite
        }
    }

    private fun thing(k: Knot): String {
        val amount = k.amountPaise?.let { Extractors.formatRupees(it) }
        val order = k.refList.firstOrNull { it.first == "OrderId" }?.second
        return when (k.type) {
            CardType.Refund -> listOfNotNull("the refund", amount?.let { "of $it" }, order?.let { "for order $it" }).joinToString(" ")
            CardType.Delivery -> order?.let { "my order $it" } ?: "my delivery"
            CardType.Callback -> "the callback you promised"
            CardType.Iou -> amount?.let { "the $it" } ?: "what we talked about"
            else -> k.title.replaceFirstChar { it.lowercase() }
        }
    }

    /** "On Fri 11 Dec you said 5-7 working days, so by Tue 22 Dec." */
    private fun promise(k: Knot): String? {
        val due = k.dueAt?.let { fmtDay(localOf(it).toLocalDate()) } ?: return null
        val said = fmtDay(localOf(k.baseAt).toLocalDate())
        val phrase = k.duePhrase?.trim()?.takeIf { it.isNotEmpty() }
        return if (phrase != null && k.baseFromMessage) "On $said you said \"$phrase\", so by $due." else "It was due on $due."
    }

    fun draft(k: Knot, step: Step, today: LocalDate = LocalDate.now()): String {
        val who = k.counterparty?.substringBefore(' ') ?: if (k.type in COMPANY_TYPES) "team" else "there"
        val late = daysLate(k, today) ?: 0
        val ids = k.refList.filter { it.first in setOf("OrderId", "UpiRef", "Reference") }.joinToString(", ") { it.second }
        return when (step) {
            Step.Polite -> "Hi $who, just checking on ${thing(k)}. ${promise(k) ?: ""} Could you let me know where it is? Thanks!".replace("  ", " ")
            Step.Firm -> "Hi $who, I'm following up again on ${thing(k)}. ${promise(k) ?: ""} It's now $late day${if (late == 1L) "" else "s"} past that. " +
                "Please sort it out by ${fmtDay(today.plusDays(2))}, or send me a reference number I can track." + (if (ids.isNotEmpty()) " (Ref: $ids)" else "")
            Step.Complaint -> buildString {
                append("Complaint against ${k.counterparty ?: "the seller"}.\n")
                if (ids.isNotEmpty()) append("Order / reference: $ids\n")
                k.amountPaise?.let { append("Amount: ${Extractors.formatRupees(it)}\n") }
                append("What was promised: ${promise(k) ?: k.title}\n")
                append("Status on ${fmtDay(today)}: not received, $late days late, despite follow-ups.\n")
                append("I request: ${if (k.type == CardType.Refund) "the refund credited to my original payment method" else "the promise to be fulfilled"} at the earliest.")
            }
        }
    }

    const val HELPLINE_URL = "https://consumerhelpline.gov.in/"
    const val REWRITE_SYSTEM = "Rewrite the draft message in the same language, script and tone as the earlier message from this person. " +
        "Keep every name, number, date and order ID exactly. Output only the rewritten message."
    const val TRANSLATE_SYSTEM = "Translate the message into simple English. It may be Tamil, Hindi, Tanglish, Hinglish or another language. " +
        "Keep names, numbers, dates and IDs exactly as written, and keep every time word (today, tomorrow, by when). " +
        "Romanized words to know: Tamil mani = o'clock, naalaiku/naale = tomorrow, inniki = today, iruku = there is, " +
        "marakaama = don't forget, kondu vaa = bring, machi/da = buddy; Hindi baje = o'clock, kal = tomorrow (or yesterday), " +
        "parso = day after tomorrow, aaj = today, bhej dena = send it. " +
        "Example: \"naalaiku 5 mani ku meeting iruku\" -> \"There's a meeting tomorrow at 5 o'clock.\" Output only the English version."
}
