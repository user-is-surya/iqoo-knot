package com.codefathers.knot.understand

import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** One message, with who sent it and when, if we could tell. */
data class ChatLine(
    val text: String,
    /** "me", a person's name, or null when unknown. */
    val speaker: String? = null,
    val at: LocalDateTime? = null,
) {
    val fromMe: Boolean? get() = when (speaker) { null -> null; ME -> true; else -> false }

    fun base(now: LocalDateTime): BaseTime = if (at != null) BaseTime(at, fromMessage = true) else BaseTime(now, fromMessage = false)

    companion object { const val ME = "me" }
}

/** What Knot was given to read: a selection, a shared text, or a chat on screen. */
data class Transcript(
    val lines: List<ChatLine>,
    val now: LocalDateTime,
    val appLabel: String? = null,
    val chatTitle: String? = null,
    val isChat: Boolean = false,
    /** Busy group: also ask for a short catch-up of what changed. */
    val catchUp: Boolean = false,
    /** What the user's friends call them, so mentions can be spotted. */
    val myName: String? = null,
) {
    /** The text the model reads. Messages are numbered so it can point back at them. */
    fun render(openKnots: List<Pair<Long, String>> = emptyList()): String = buildString {
        append("Now: ${fmtDay(now.toLocalDate())} ${now.year}, ${fmtTime(now.toLocalTime())}.")
        appLabel?.let { append(" App: $it.") }
        chatTitle?.let { append(" Chat: $it.") }
        if (catchUp) append(" Catch-up: yes.")
        append('\n')
        if (openKnots.isNotEmpty()) {
            append("Open knots:\n")
            for ((id, title) in openKnots) append("[K$id] $title\n")
        }
        append(if (isChat) "Messages:\n" else "Text:\n")
        lines.forEachIndexed { i, l ->
            append("[${i + 1}] ")
            val who = when (l.speaker) { null -> if (isChat) "someone" else null; ChatLine.ME -> "me"; else -> l.speaker }
            val whenText = l.at?.let { "${fmtDay(it.toLocalDate())}, ${fmtTime(it.toLocalTime())}" }
            val head = listOfNotNull(whenText, who).joinToString(", ")
            if (head.isNotEmpty()) append(head).append(": ")
            append(l.text.replace('\n', ' ').take(600))
            append('\n')
        }
    }

    companion object {
        /** A selection or shared text: one message, sender and time unknown. */
        fun ofText(text: String, now: LocalDateTime, appLabel: String?): Transcript =
            Transcript(listOf(ChatLine(text.trim())), now, appLabel)
    }
}

/** A piece of text on screen, with its position, as the screen reader saw it. */
data class ScreenNode(
    val text: String,
    val id: String?,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val editable: Boolean = false,
)

/**
 * Turns the views of a chat screen into a transcript: who said what, and when. Works from
 * positions (bubbles on the right are mine) so it fits most chat apps, with WhatsApp's view
 * ids used where they help.
 */
object ChatLayout {

    fun transcript(nodes: List<ScreenNode>, screenWidth: Int, screenHeight: Int, now: LocalDateTime, appLabel: String?): Transcript {
        val sorted = nodes.filter { it.text.isNotBlank() && !it.editable }.sortedWith(compareBy({ it.top }, { it.left }))
        val title = sorted.firstOrNull { it.id == "conversation_contact_name" }?.text
            ?: sorted.firstOrNull { it.bottom < screenHeight * 0.13 && it.text.length in 2..40 && !CHROME.matches(it.text.trim()) }?.text

        val lines = ArrayList<ChatLine>()
        val tops = ArrayList<Int>()
        var day: LocalDate? = null
        var pendingName: String? = null
        var sawChat = false

        for (n in sorted) {
            val t = n.text.trim()
            if (n.bottom < screenHeight * 0.11) continue // toolbar: title, "online", icons
            if (CHROME.matches(t)) continue
            dayHeader(t, now.toLocalDate())?.let { if (isCentered(n, screenWidth)) { day = it; sawChat = true; continue } }
            timeOnly(t)?.let { time ->
                // a time stamp belongs to the message just above it
                val i = lines.lastIndex
                if (i >= 0 && lines[i].at == null) lines[i] = lines[i].copy(at = LocalDateTime.of(day ?: now.toLocalDate(), time))
                sawChat = true
                continue
            }
            if (n.id == "name_in_group" || n.id == "name_in_group_tv") { pendingName = t.removePrefix("~").trim(); continue }

            val side = side(n, screenWidth)
            val speaker = when {
                side == Side.Right -> ChatLine.ME
                pendingName != null -> pendingName
                side == Side.Left && lines.isNotEmpty() && lines.last().speaker != ChatLine.ME &&
                    tops.isNotEmpty() && n.top - tops.last() < screenHeight * 0.06 -> lines.last().speaker
                else -> null
            }
            pendingName = null
            if (side == Side.Unknown && t.length < 3) continue
            lines += ChatLine(t, speaker)
            tops += n.bottom
        }
        val isChat = sawChat || lines.any { it.speaker == ChatLine.ME }
        return Transcript(if (isChat) lines else lines.map { it.copy(speaker = null) }, now, appLabel, title, isChat)
    }

    private enum class Side { Left, Right, Unknown }

    private fun side(n: ScreenNode, w: Int): Side {
        val leftGap = n.left.toFloat() / w
        val rightGap = (w - n.right).toFloat() / w
        return when {
            leftGap > 0.16f && rightGap < 0.14f -> Side.Right
            leftGap < 0.14f && rightGap > 0.06f -> Side.Left
            leftGap < 0.14f -> Side.Left
            else -> Side.Unknown
        }
    }

    private fun isCentered(n: ScreenNode, w: Int) = kotlin.math.abs((n.left + n.right) / 2 - w / 2) < w * 0.12

    private val TIME_ONLY = Regex("^(\\d{1,2})[:.](\\d{2})\\s*([ap]\\.?m\\.?)?(?:\\s*[✓✔]+)?$", RegexOption.IGNORE_CASE)
    val CHROME = Regex(
        "(?i)^(online|typing…|typing\\.\\.\\.|tap here for (group|contact) info|last seen.*|message|type a message|" +
            "messages and calls are end-to-end encrypted.*|edited|forwarded|.*unread messages?|you|voice call|video call|" +
            "search|more options|back|navigate up|emoji|attach|camera|send|record voice message|\\d+ new messages?)$",
    )
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val DMY = Regex("^(\\d{1,2})\\s+([a-z]+)\\s+(\\d{4})$", RegexOption.IGNORE_CASE)
    private val MDY = Regex("^([a-z]+)\\s+(\\d{1,2}),?\\s+(\\d{4})$", RegexOption.IGNORE_CASE)
    private val NUMERIC = Regex("^(\\d{1,2})/(\\d{1,2})/(\\d{2,4})$")

    fun timeOnly(line: String): LocalTime? {
        val m = TIME_ONLY.matchEntire(line) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        val ap = m.groupValues[3].lowercase()
        if (ap.startsWith("p") && h < 12) h += 12
        if (ap.startsWith("a") && h == 12) h = 0
        return if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
    }

    fun dayHeader(line: String, today: LocalDate): LocalDate? {
        val l = line.lowercase()
        when (l) {
            "today" -> return today
            "yesterday" -> return today.minusDays(1)
        }
        DayOfWeek.entries.firstOrNull { it.name.lowercase() == l }?.let { return today.with(TemporalAdjusters.previous(it)) }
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
