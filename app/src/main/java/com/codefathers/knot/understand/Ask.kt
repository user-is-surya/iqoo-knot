package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** An answer to a question about the user's knots, with the knots it came from. */
data class AskAnswer(val text: String, val sources: List<Knot>, val exact: Boolean)

/**
 * Ask Knot, offline. Questions about money and dues are worked out exactly from the ledger;
 * everything else is a search over the knots, answered straight from the matching card when it
 * can be (a Wi-Fi password, a due date) and by Gemma only when it needs wording.
 */
object Ask {
    enum class Kind { Due, OwedToMe, IOwe, Wifi, Search }

    /** Chip questions. Each one is shown only when the user's own knots can answer it. */
    const val Q_LATE = "What's late?"
    const val Q_TODAY = "What's due today?"
    const val Q_WEEK = "What's due this week?"
    const val Q_OWED = "Who owes me money?"
    const val Q_OWE = "What do I owe?"
    const val Q_WIFI = "Wi-Fi passwords"

    /** Said when nothing matches, so the user knows what to try next. */
    const val NO_MATCH = "Nothing in your knots matches that. Try a name, a shop or a word from the message."
    const val NOTHING_SAVED = "You haven't saved anything yet, so there's nothing to look in."

    /** "Nothing about gas booking in your knots yet.": the no-match line, naming what was asked. */
    fun noMatch(q: String): String {
        val words = keywords(q).filter { it.length >= 3 && it.any(Char::isLetter) }.take(3)
        return if (words.isEmpty()) NO_MATCH else "Nothing about ${words.joinToString(" ")} in your knots yet."
    }

    private val WIFI_Q = Regex("(?i)wi-?fi|password")
    private val WIFI_WORDS = setOf("wifi", "password", "passwords", "all", "saved", "list", "network", "networks", "my")
    private val LATE_Q = Regex("(?i)\\b(late|overdue|missed)\\b")

    private val OWED_TO_ME = Regex("(?i)owe(?:s|d)? me|owed to me|people owe|who owes|enakku .{0,20}(?:tharanum|kudukkanum|varanum)|mujhe .{0,15}(?:dene|milne)")
    private val I_OWE = Regex("(?i)(?:do|should|must) i (?:owe|pay)|i owe|what do i (?:owe|have to pay)|naan .{0,20}(?:tharanum|kudukkanum|kattanum)|mujhe .{0,15}(?:dena|bharna)|bills?")
    private val DUE = Regex("(?i)\\b(due|pending|deadlines?|this week|next week|today|tomorrow|tonight|tmrw|naalaiku|indru|inniki|aaj|kal|coming up|what'?s on|schedule)\\b")

    private val STOP = setOf(
        "what", "whats", "what's", "is", "the", "a", "an", "of", "for", "to", "my", "me", "i", "do", "does", "did", "when", "where", "which",
        "who", "how", "much", "many", "please", "pls", "tell", "show", "give", "find", "about", "and", "or", "in", "on", "at", "it", "this", "that",
        "enna", "ena", "eppo", "epo", "eppa", "enga", "yaaru", "evvalavu", "varum", "irukku", "iruku", "da", "di", "bro", "sollu",
        "kya", "kab", "kahan", "kaun", "kitna", "kitne", "hai", "hain", "ka", "ki", "ke", "batao", "bata", "mera", "meri",
    )
    private val SYNONYMS = mapOf("wi-fi" to "wifi", "pwd" to "password", "pass" to "password", "pw" to "password", "paise" to "money", "rs" to "money")

    fun kind(q: String): Kind = when {
        OWED_TO_ME.containsMatchIn(q) -> Kind.OwedToMe
        I_OWE.containsMatchIn(q) && !q.contains("password", true) -> Kind.IOwe
        // "wifi passwords" with no name in it: list every saved network
        WIFI_Q.containsMatchIn(q) && keywords(q).all { it in WIFI_WORDS } -> Kind.Wifi
        DUE.containsMatchIn(q) || LATE_Q.containsMatchIn(q) -> Kind.Due
        else -> Kind.Search
    }

    /**
     * The chips under the question box, built from the user's open knots. A chip only shows when
     * its answer would have something in it, so a fresh install shows none.
     */
    fun suggestions(open: List<Knot>, today: LocalDate): List<String> {
        val live = open.filter { it.status == Status.Open }
        fun has(q: String) = exact(q, live, today)?.sources?.isNotEmpty() == true
        val out = mutableListOf<String>()
        if (has(Q_LATE)) out += Q_LATE
        val todayCount = exact(Q_TODAY, live, today)?.sources?.size ?: 0
        val weekCount = exact(Q_WEEK, live, today)?.sources?.size ?: 0
        if (todayCount > 0) out += Q_TODAY
        if (weekCount > todayCount) out += Q_WEEK
        if (live.any { it.direction == Direction.OwedToYou && it.amountPaise != null }) out += Q_OWED
        if (live.any { it.direction == Direction.YouOwe }) out += Q_OWE
        if (live.any { wifiPassword(it) != null }) out += Q_WIFI
        return out
    }

    private fun wifiPassword(k: Knot): String? = k.refList.firstOrNull { it.first == "WifiPassword" }?.second

    /**
     * Every saved Wi-Fi password. Private ones are only spelled out when the caller will unlock
     * them first (the Ask screen does); anything else just says they are private.
     */
    private fun wifi(open: List<Knot>, showPrivate: Boolean): AskAnswer? {
        val nets = open.filter { wifiPassword(it) != null }
        if (nets.isEmpty()) return null
        fun line(k: Knot): String {
            val name = k.refList.firstOrNull { it.first == "WifiName" }?.second
            val pw = if (k.sensitive && !showPrivate) "password is private, unlock in Knot to see it" else "password ${wifiPassword(k)}"
            return listOfNotNull(name?.let { "Wi-Fi $it" }, pw).joinToString(", ")
        }
        val text = if (nets.size == 1) line(nets[0]).replaceFirstChar { it.uppercase() } + "."
        else "${nets.size} Wi-Fi passwords: " + nets.joinToString("; ") { line(it).removePrefix("Wi-Fi ") } + "."
        return AskAnswer(text, nets, true)
    }

    fun keywords(q: String): List<String> = q.lowercase()
        .split(Regex("[^\\p{L}\\p{M}\\p{N}'-]+"))
        .map { SYNONYMS[it] ?: it.removeSuffix("'s") }
        .filter { it.length > 1 && it !in STOP }
        .distinct()

    /** Questions the ledger answers exactly: sums and due lists. Null if it's a search question. */
    fun exact(q: String, open: List<Knot>, today: LocalDate, showPrivate: Boolean = false): AskAnswer? = when (kind(q)) {
        Kind.OwedToMe -> money(open.filter { it.direction == Direction.OwedToYou }, "People owe you", "Nobody owes you anything right now.")
        Kind.IOwe -> money(open.filter { it.direction == Direction.YouOwe }, "You owe", "You don't owe anything right now.")
        Kind.Due -> due(q, open, today)
        Kind.Wifi -> wifi(open, showPrivate)
        Kind.Search -> null
    }

    private fun money(list: List<Knot>, head: String, none: String): AskAnswer {
        val withMoney = list.filter { it.amountPaise != null }
        if (list.isEmpty()) return AskAnswer(none, emptyList(), true)
        val total = withMoney.sumOf { it.amountPaise!! }
        val text = if (withMoney.isEmpty()) "$head: ${list.size} thing${if (list.size == 1) "" else "s"}, no amounts written."
        else "$head ${Extractors.formatRupees(total)} in all, across ${withMoney.size} knot${if (withMoney.size == 1) "" else "s"}" +
            (if (list.size > withMoney.size) ", plus ${list.size - withMoney.size} without an amount." else ".")
        return AskAnswer(text, list.sortedByDescending { it.amountPaise ?: 0 }, true)
    }

    private fun due(q: String, open: List<Knot>, today: LocalDate): AskAnswer {
        val l = q.lowercase()
        if (LATE_Q.containsMatchIn(l) && !DUE.containsMatchIn(l)) {
            val late = open.filter { it.dueAt != null && it.direction != Direction.None && localOf(it.dueAt).toLocalDate().isBefore(today) }
                .sortedBy { it.dueAt }
            val text = if (late.isEmpty()) "Nothing is late. You're all caught up."
            else "${late.size} thing${if (late.size == 1) " is" else "s are"} late: " + late.joinToString("; ") { k ->
                "${k.title} (was due ${fmtDay(localOf(k.dueAt!!).toLocalDate())})"
            } + "."
            return AskAnswer(text, late, true)
        }
        val (from, to, label) = when {
            Regex("\\b(today|tonight|indru|inniki|aaj)\\b").containsMatchIn(l) -> Triple(today, today, "today")
            Regex("\\b(tomorrow|tmrw|naalaiku|kal)\\b").containsMatchIn(l) -> Triple(today.plusDays(1), today.plusDays(1), "tomorrow")
            Regex("\\bnext week\\b").containsMatchIn(l) -> {
                val mon = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                Triple(mon, mon.plusDays(6), "next week")
            }
            else -> Triple(today, today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)), "this week")
        }
        val list = open.filter { it.dueAt != null }.filter { k -> localOf(k.dueAt!!).toLocalDate().let { !it.isBefore(from) && !it.isAfter(to) } }
            .sortedBy { it.dueAt }
        val late = open.count { it.dueAt != null && localOf(it.dueAt).toLocalDate().isBefore(today) && it.direction != Direction.None }
        val text = when {
            list.isEmpty() -> "Nothing due $label." + if (late > 0) " $late knot${if (late == 1) " is" else "s are"} late though." else ""
            else -> "${list.size} thing${if (list.size == 1) "" else "s"} due $label: " + list.joinToString("; ") { k ->
                val d = localOf(k.dueAt!!)
                "${k.title} (${fmtDay(d.toLocalDate())}${if (k.dueHasTime) ", " + fmtTime(d.toLocalTime()) else ""})"
            } + if (late > 0) ". Also $late late." else "."
        }
        return AskAnswer(text, list, true)
    }

    /** Ranks search hits by how many of the question's words each one has. */
    fun rank(q: String, hits: List<Knot>): List<Knot> {
        val words = keywords(q)
        return hits.map { k ->
            val hay = listOfNotNull(k.title, k.counterparty, k.refs, k.place, k.sourceText).joinToString(" ").lowercase()
                .replace("wi-fi", "wifi")
            k to words.count { hay.contains(it) } + (if (k.status == Status.Open) 0.5 else 0.0)
        }.filter { it.second >= 1 }.sortedByDescending { it.second }.map { it.first }
    }

    /** Answers straight from a card, no model: a Wi-Fi password, a reference number, a due date. */
    fun direct(q: String, top: Knot): AskAnswer? {
        val l = q.lowercase()
        val refs = top.refList.toMap()
        if (top.type == CardType.Wifi || "password" in l || "wifi" in l || "wi-fi" in l) {
            val pw = refs["WifiPassword"]
            if (pw != null) return AskAnswer(
                listOfNotNull(refs["WifiName"]?.let { "Wi-Fi $it" }, "password $pw").joinToString(", ").replaceFirstChar { it.uppercase() } + ".",
                listOf(top), true,
            )
        }
        if (Regex("\\b(pnr|ref|reference|order|upi|ifsc|gst|id|number)\\b").containsMatchIn(l) && refs.isNotEmpty()) {
            return AskAnswer(top.refList.filter { it.first != "WifiPassword" }.joinToString(", ") { "${label(it.first)} ${it.second}" } + ".", listOf(top), true)
        }
        // already kept: say so, not the old due date
        if (top.status == Status.Done && Regex("\\b(when|eppo|epo|kab|date|time|day|back|came|vandh|aaya|wapas)").containsMatchIn(l)) {
            val on = top.doneAt?.let { " on " + fmtDay(localOf(it).toLocalDate()) } ?: ""
            return AskAnswer("${top.title}: done$on" + (top.untieNote?.let { " ($it)" } ?: "") + ".", listOf(top), true)
        }
        if (Regex("\\b(when|eppo|epo|kab|date|time|day)\\b").containsMatchIn(l) && top.dueAt != null) {
            val d = localOf(top.dueAt)
            return AskAnswer("${top.title}: ${fmtDay(d.toLocalDate())}${if (top.dueHasTime) ", " + fmtTime(d.toLocalTime()) else ""}" +
                (top.dueExplanation?.let { " ($it)" } ?: "") + ".", listOf(top), true)
        }
        return null
    }

    private fun label(kind: String) = when (kind) {
        "Pnr" -> "PNR"; "UpiRef" -> "UPI ref"; "UpiId" -> "UPI ID"; "OrderId" -> "Order"; "Ifsc" -> "IFSC"; "Gstin" -> "GSTIN"
        "WifiName" -> "Wi-Fi"; else -> kind
    }

    /** What Gemma is shown to word an answer: the matching knots only, numbered. */
    fun facts(hits: List<Knot>): String = hits.take(4).joinToString("\n") { k ->
        val due = k.dueAt?.let { localOf(it) }?.let { " | due ${fmtDay(it.toLocalDate())}${if (k.dueHasTime) " " + fmtTime(it.toLocalTime()) else ""}" } ?: ""
        "[K${k.id}] ${k.title}${k.counterparty?.let { " | with $it" } ?: ""}${k.amountPaise?.let { " | " + Extractors.formatRupees(it) } ?: ""}$due" +
            "${k.place?.let { " | at $it" } ?: ""}${if (k.status == Status.Done) " | done" else ""} | said: \"${k.sourceText.take(200).replace('\n', ' ')}\""
    }

    const val SYSTEM = "You answer questions about the user's saved notes (knots). Use only the knots given. " +
        "Answer in one or two short sentences, in the same language and script as the question. " +
        "If the knots don't answer it, say you couldn't find it. Never invent names, numbers or dates."
}
