package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.understand.tier0.BaseTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** One message read off a chat screen, with when it was sent if the screen showed it. */
data class ScreenMessage(val text: String, val base: BaseTime)

/**
 * Splits screen text (one line per view, as the reader returns it) into messages, using the
 * chat's day headers ("Today", "Yesterday", "16 December 2026") and time stamps ("9:41 pm")
 * so relative dates count from when each message was sent.
 */
object ScreenSplitter {

    fun split(screen: String, now: LocalDateTime): List<ScreenMessage> {
        val out = ArrayList<Pair<String, LocalDate?>>()
        val times = HashMap<Int, LocalTime>()
        var day: LocalDate? = null
        for (raw in screen.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            dayHeader(line, now.toLocalDate())?.let { day = it; continue }
            timeOnly(line)?.let { t -> if (out.isNotEmpty() && out.lastIndex !in times) times[out.lastIndex] = t; continue }
            if (line.length < 6 || CHROME.matches(line)) continue
            out += line to day
        }
        return out.mapIndexed { i, (text, d) ->
            val t = times[i]
            val base = when {
                t != null -> BaseTime(LocalDateTime.of(d ?: now.toLocalDate(), t), fromMessage = true)
                d != null -> BaseTime(d.atTime(now.toLocalTime().takeIf { d == now.toLocalDate() } ?: LocalTime.NOON), fromMessage = true)
                else -> BaseTime(now, fromMessage = false)
            }
            ScreenMessage(text, base)
        }
    }

    /** The messages worth offering as knots: anything with a due date, a promise or a useful detail. */
    fun candidates(screen: String, now: LocalDateTime, sourcePackage: String?, sourceLabel: String?, limit: Int = 8): List<Draft> =
        split(screen, now)
            .map { Understand.quick(it.text, it.base, null, sourcePackage, sourceLabel) }
            .filter { d ->
                d.blockedReason == null && (
                    d.due != null ||
                        (d.type.promise && d.route.confident) ||
                        d.type in setOf(CardType.Event, CardType.Wifi, CardType.Travel, CardType.Bill, CardType.Refund)
                    )
            }
            .distinctBy { it.text }
            .takeLast(limit) // the newest messages are at the bottom of a chat
            .reversed()

    private val TIME_ONLY = Regex("^(\\d{1,2})[:.](\\d{2})\\s*([ap]\\.?m\\.?)?(?:\\s*[✓✔]+)?$", RegexOption.IGNORE_CASE)
    private val CHROME = Regex(
        "(?i)^(online|typing…|typing\\.\\.\\.|tap here for group info|tap here for contact info|last seen.*|message|type a message|" +
            "messages and calls are end-to-end encrypted.*|you|edited|forwarded|.*unread messages?)$",
    )
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val DMY = Regex("^(\\d{1,2})\\s+([a-z]+)\\s+(\\d{4})$", RegexOption.IGNORE_CASE)
    private val MDY = Regex("^([a-z]+)\\s+(\\d{1,2}),?\\s+(\\d{4})$", RegexOption.IGNORE_CASE)
    private val NUMERIC = Regex("^(\\d{1,2})/(\\d{1,2})/(\\d{2,4})$")

    private fun timeOnly(line: String): LocalTime? {
        val m = TIME_ONLY.matchEntire(line) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        val ap = m.groupValues[3].lowercase()
        if (ap.startsWith("p") && h < 12) h += 12
        if (ap.startsWith("a") && h == 12) h = 0
        return if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
    }

    private fun dayHeader(line: String, today: LocalDate): LocalDate? {
        val l = line.lowercase()
        when (l) {
            "today" -> return today
            "yesterday" -> return today.minusDays(1)
        }
        DayOfWeek.entries.firstOrNull { it.name.lowercase() == l }?.let {
            return today.with(TemporalAdjusters.previous(it))
        }
        fun month(s: String) = MONTHS.indexOfFirst { s.lowercase().startsWith(it) }.takeIf { it >= 0 }?.plus(1)
        DMY.matchEntire(line)?.let { m ->
            val mo = month(m.groupValues[2]) ?: return null
            return runCatching { LocalDate.of(m.groupValues[3].toInt(), mo, m.groupValues[1].toInt()) }.getOrNull()
        }
        MDY.matchEntire(line)?.let { m ->
            val mo = month(m.groupValues[1]) ?: return null
            return runCatching { LocalDate.of(m.groupValues[3].toInt(), mo, m.groupValues[2].toInt()) }.getOrNull()
        }
        NUMERIC.matchEntire(line)?.let { m ->
            val y = m.groupValues[3].toInt().let { if (it < 100) it + 2000 else it }
            return runCatching { LocalDate.of(y, m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
        }
        return null
    }
}
