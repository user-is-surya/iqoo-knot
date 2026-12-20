package com.codefathers.knot.ui.components

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class DueTone { Late, Soon, Later }

data class DueLabel(val text: String, val sub: String?, val tone: DueTone)

fun localOf(millis: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

/** Events and trips happen "on" a day. Only promises and bills are "due". */
fun isAppointment(type: CardType?): Boolean = type == CardType.Event || type == CardType.Travel

/** The word in front of a date for this kind of card: "On" for an event or trip, "Due" for the rest. */
fun dueWord(type: CardType?): String = if (isAppointment(type)) "On" else "Due"

/**
 * "Due today, 10 AM" / "Due Tue 22 Dec" + "in 5 days" / "2 days late".
 * For an event or trip ([appointment]) it reads "Today, 4:30 PM" / "On Wed 23 Dec" / "Was on Sat 19 Dec",
 * because a meeting that already happened is over, not late.
 */
fun dueLabel(dueAt: Long, hasTime: Boolean, now: LocalDateTime = LocalDateTime.now(), appointment: Boolean = false): DueLabel {
    val due = localOf(dueAt)
    val days = ChronoUnit.DAYS.between(now.toLocalDate(), due.toLocalDate())
    val time = if (hasTime) ", ${fmtTime(due.toLocalTime())}" else ""
    val late = if (hasTime) due.isBefore(now) else days < 0
    if (appointment) return when {
        late && days < 0 -> DueLabel("Was on ${fmtDay(due.toLocalDate())}$time", null, DueTone.Later)
        late -> DueLabel("Earlier today$time", null, DueTone.Later)
        days == 0L -> DueLabel("Today$time", null, DueTone.Soon)
        days == 1L -> DueLabel("Tomorrow$time", null, DueTone.Soon)
        else -> DueLabel("On ${fmtDay(due.toLocalDate())}$time", "in $days days", DueTone.Later)
    }
    return when {
        late && days < 0 -> DueLabel("${-days} day${if (days < -1) "s" else ""} late", "was due ${fmtDay(due.toLocalDate())}$time", DueTone.Late)
        late -> DueLabel("Late today", "was due at ${fmtTime(due.toLocalTime())}", DueTone.Late)
        days == 0L -> DueLabel("Due today$time", null, DueTone.Soon)
        days == 1L -> DueLabel("Due tomorrow$time", null, DueTone.Soon)
        else -> DueLabel("Due ${fmtDay(due.toLocalDate())}$time", "in $days days", DueTone.Later)
    }
}

/** [dueLabel] picked for the card type. */
fun dueLabelFor(type: CardType, dueAt: Long, hasTime: Boolean, now: LocalDateTime = LocalDateTime.now()): DueLabel =
    dueLabel(dueAt, hasTime, now, appointment = isAppointment(type))

fun rupees(paise: Long): String = Extractors.formatRupees(paise)

/**
 * Where a knot came from, as people would say it, or null when it isn't worth showing.
 * Knot itself, the adb shell, a package name or "unknown" mean nothing to the user. When the
 * app name is the same as the other party it is dropped too, so a row never says "Flipkart · from Flipkart".
 */
fun shownSource(label: String?, counterparty: String? = null): String? {
    val l = label?.trim().orEmpty()
    if (l.isEmpty()) return null
    if (l.lowercase() in HIDDEN_SOURCES) return null
    if (l.contains('.') && !l.contains(' ') && l == l.lowercase()) return null // a package name like com.foo.bar
    if (counterparty != null && l.equals(counterparty.trim(), ignoreCase = true)) return null
    return l
}

private val HIDDEN_SOURCES = setOf("knot", "shell", "android", "android system", "unknown", "system ui", "com.android.shell")

/**
 * A title without the amount when the amount is already shown next to it.
 * "Refund of Rs1,249 for order OD43" -> "Refund for order OD43". Only trims when what's left still reads.
 */
fun titleWithoutAmount(title: String, amountPaise: Long?): String {
    if (amountPaise == null) return title
    val rupeesWhole = amountPaise / 100
    // allow any comma grouping (1,249 / 1,00,000 / 100,000)
    val digits = rupeesWhole.toString().toList().joinToString(",?")
    val money = Regex("""\s*(?:of\s+)?(?:₹|rs\.?|inr)\s?$digits(?:\.\d{1,2})?(?!\d|,\d)(?:/-)?""",RegexOption.IGNORE_CASE)
    val out = title.replace(money, "").replace(Regex("\\s{2,}"), " ").trim().trimEnd(',', ':', '-').trim()
    return if (out.length >= 4 && out.any { it.isLetter() }) out else title
}
