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
    /** When this message is a poll: its question and options, as on screen. */
    val poll: PollInfo? = null,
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
    /**
     * The text the model reads. Messages are numbered so it can point back at them.
     * [budget] caps the message part (in characters, set per phone): when a long chat doesn't
     * fit, the oldest messages are left out and the rest keep their numbers.
     */
    fun render(openKnots: List<Pair<Long, String>> = emptyList(), budget: Int = Int.MAX_VALUE): String = buildString {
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
        val rows = lines.mapIndexed { i, l ->
            val who = when (l.speaker) { null -> if (isChat) "someone" else null; ChatLine.ME -> "me"; else -> l.speaker }
            val whenText = l.at?.let { "${fmtDay(it.toLocalDate())}, ${fmtTime(it.toLocalTime())}" }
            val head = listOfNotNull(whenText, who).joinToString(", ")
            // a picture or a document keeps its rows apart; chat messages are one line each
            val body = l.text.replace("\n", if (isChat) " " else " / ").take(if (isChat) 600 else 1400)
            "[${i + 1}] " + (if (head.isNotEmpty()) "$head: " else "") + body + "\n"
        }
        // newest messages matter most: walk back from the end while they fit (always keep the last one)
        var from = rows.size
        var used = 0
        while (from > 0 && (from == rows.size || used + rows[from - 1].length <= budget)) {
            used += rows[from - 1].length
            from--
        }
        if (from > 0) append("(${from} older messages left out)\n")
        for (i in from until rows.size) append(rows[i])
    }

    companion object {
        /** A selection or shared text: one message, time unknown, sender unknown unless given. */
        fun ofText(text: String, now: LocalDateTime, appLabel: String?, speaker: String? = null): Transcript =
            Transcript(listOf(ChatLine(text.trim(), speaker)), now, appLabel)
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
    /** Has an accessibility label too (WhatsApp puts one on the sender's name). */
    val described: Boolean = false,
    /** Inside the n-th checkbox of its row (a poll option), or -1. */
    val inCheck: Int = -1,
    val checked: Boolean = false,
)

data class PollOption(val label: String, val votes: Int?, val mine: Boolean)
data class PollInfo(val question: String, val options: List<PollOption>, val multi: Boolean) {
    fun describe() = "POLL: $question. Options: " + options.joinToString(", ") { o ->
        o.label + listOfNotNull(o.votes?.let { "$it vote${if (it == 1) "" else "s"}" }, if (o.mine) "you voted" else null)
            .takeIf { it.isNotEmpty() }?.joinToString(", ", " (", ")").orEmpty()
    }
}

/**
 * Turns the views of a chat screen into a transcript: who said what, and when. Works from
 * positions (bubbles on the right are mine) so it fits most chat apps, with WhatsApp's view
 * ids used where they help.
 */
object ChatLayout {

    /**
     * A chat read as rows of its message list (one row per message), the way WhatsApp builds it:
     * the sender's name is the first, labelled text in a bubble; polls are checkboxes. Much
     * sturdier than guessing from loose text.
     */
    fun fromRows(rows: List<List<ScreenNode>>, w: Int, h: Int, now: LocalDateTime, appLabel: String?, title: String?): Transcript {
        val lines = ArrayList<ChatLine>()
        var day: LocalDate? = null
        var lastLeftSpeaker: String? = null
        var lastSide: Side? = null
        for (row in rows) {
            val texts = row.filter { it.text.isNotBlank() && !it.editable }.sortedWith(compareBy({ it.top }, { it.left }))
            if (texts.isEmpty()) continue
            // a day header or a system note: one centred text
            if (texts.size == 1 && isCentered(texts[0], w)) {
                dayHeader(texts[0].text.trim(), now.toLocalDate())?.let { day = it }
                lastSide = null
                continue
            }
            var time: LocalTime? = null
            val kept = texts.filter { n ->
                val t = n.text.trim()
                val tm = timeOnly(t)
                when {
                    tm != null -> { time = tm; false }
                    CHROME.matches(t) || ROW_CHROME.matches(t) -> false
                    t.length <= 2 && n.right < w * 0.11 -> false // avatar initial
                    else -> true
                }
            }
            if (kept.isEmpty()) continue
            val left = kept.minOf { it.left }
            val right = kept.maxOf { it.right }
            val side = when {
                left > w * 0.16 && right > w * 0.86 -> Side.Right
                else -> Side.Left
            }

            // sender: the first labelled text at the top of the bubble, with anything on its line ("~ Priya")
            var speaker: String? = null
            var body = kept
            val first = kept.first()
            if (side == Side.Left && first.described && first.inCheck < 0 && kept.any { it.top >= first.bottom - 6 }) {
                val band = kept.filter { it.inCheck < 0 && kotlin.math.abs(it.top - first.top) < 24 }
                val names = band.map { it.text.trim().removePrefix("~").trim() }.filter { it.isNotEmpty() }
                speaker = names.firstOrNull { n -> n.any(Char::isLetter) && !n.startsWith("+") } ?: names.firstOrNull()
                body = kept - band.toSet()
            }
            if (side == Side.Right) speaker = ChatLine.ME
            else if (speaker == null && lastSide == Side.Left) speaker = lastLeftSpeaker

            // a poll: options are checkboxes, each with a label and a vote count
            val options = body.filter { it.inCheck >= 0 }.groupBy { it.inCheck }.toSortedMap().values.mapNotNull { opt ->
                val label = opt.filter { it.text.any(Char::isLetter) }.minByOrNull { it.left }?.text?.trim() ?: return@mapNotNull null
                val votes = opt.firstOrNull { it.text.trim().all(Char::isDigit) }?.text?.trim()?.toIntOrNull()
                PollOption(label, votes, opt.any { it.checked })
            }
            val rest = body.filter { it.inCheck < 0 }.map { it.text.trim() }
            val at = time?.let { LocalDateTime.of(day ?: now.toLocalDate(), it) }
            val line = if (options.isNotEmpty()) {
                val multi = rest.any { it.equals("Select one or more", ignoreCase = true) }
                val question = rest.firstOrNull { !POLL_CHROME.matches(it) } ?: "Poll"
                val p = PollInfo(question, options, multi)
                ChatLine(p.describe(), speaker, at, p)
            } else {
                val text = rest.filterNot { POLL_CHROME.matches(it) }.joinToString(" ").trim()
                if (text.isEmpty()) continue
                ChatLine(text, speaker, at)
            }
            lines += line
            lastSide = side
            if (side == Side.Left) lastLeftSpeaker = speaker
        }
        return Transcript(lines, now, appLabel, title, isChat = true)
    }

    private val ROW_CHROME = Regex("(?i)^(forwarded|forwarded many times|edited|this message was deleted|you deleted this message|tap to load|view once|waiting for this message.*)$")
    private val POLL_CHROME = Regex("(?i)^(select one|select one or more|view votes|poll)$")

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
