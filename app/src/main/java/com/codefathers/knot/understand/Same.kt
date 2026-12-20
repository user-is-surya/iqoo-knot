package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import java.time.LocalDate

/** An open knot, as much as we need to tell if a new message is about it. */
data class OpenKnot(
    val id: Long,
    val title: String,
    val text: String,
    val due: LocalDate?,
    val place: String?,
    val chat: String? = null,
    val source: String? = null,
    /** Reference values (order ID, PNR, booking ID...), the strongest sign two things are one. */
    val refs: List<String> = emptyList(),
)

/**
 * Tells when two things are the same real-world thing: a reminder repeated in a group, a
 * follow-up, or something already tied. Word overlap on the words that carry meaning, helped
 * by the due date; no model needed.
 */
object Same {

    /** How alike two drafts are, 0..1. */
    fun score(a: Draft, b: Draft): Double {
        if (!compatible(a.type, b.type)) return 0.0
        // "Arjun owes 300" and "Priya owes 300" are two knots, however alike the words
        // (money only: in a group, Priya's "reminder: record due tmrw" repeats Rahul's, it is not a second task)
        val money = a.type in MONEY || b.type in MONEY
        if (money && a.counterparty != null && b.counterparty != null && !a.counterparty.equals(b.counterparty, ignoreCase = true)) return 0.0
        val tj = jaccard(words(a.title), words(b.title))
        // Two knots read out of one message share all of its words, so only their titles can
        // tell them apart ("Dinner at Saravana Bhavan" and "Call Ravi" from the same text).
        if (a.sourceIndex == b.sourceIndex && a.text == b.text) {
            val sameDay = a.due != null && b.due != null && a.due.date == b.due.date
            return (tj + if (sameDay && tj >= 0.25) 0.2 else 0.0).coerceIn(0.0, 1.0)
        }
        val j = jaccard(words(a.title + " " + a.text), words(b.title + " " + b.text))
        val sameDay = a.due != null && b.due != null && a.due.date == b.due.date
        val clash = a.due != null && b.due != null && a.due.date != b.due.date
        var s = maxOf(j, tj)
        if (sameDay) s += 0.2
        if (clash && a.type != CardType.Event) s -= 0.1 // a moved date is still the same thing for events
        return s.coerceIn(0.0, 1.0)
    }

    fun isSame(a: Draft, b: Draft) = score(a, b) >= 0.45

    /**
     * Adds [d] to [list], folding it into an earlier draft about the same thing. The newest
     * message wins for the details (a reminder usually repeats or corrects), but nothing known
     * is lost.
     */
    fun mergeInto(list: List<Draft>, d: Draft): List<Draft> {
        val i = list.indexOfFirst { isSame(it, d) }
        if (i < 0) return list + d
        val old = list[i]
        val (newer, older) = if (d.sourceIndex >= old.sourceIndex) d to old else old to d
        val merged = newer.copy(
            due = newer.due ?: older.due,
            place = newer.place ?: older.place,
            counterparty = newer.counterparty ?: older.counterparty,
            amountPaise = newer.amountPaise ?: older.amountPaise,
            updatesKnotId = newer.updatesKnotId ?: older.updatesKnotId,
            alreadyTied = newer.alreadyTied || older.alreadyTied,
            // two knots read out of one message are one mention, not "said 2 times"
            mentions = if (old.sourceIndex == d.sourceIndex && old.text == d.text) maxOf(old.mentions, d.mentions) else old.mentions + d.mentions,
            replaces = newer.replaces ?: changedFrom(older, newer) ?: older.replaces,
        )
        return list.toMutableList().also { it[i] = merged }
    }

    /**
     * What a later message changed about the same thing: the old place, else the old day or time.
     * Null when nothing moved (a plain reminder).
     */
    fun changedFrom(older: Draft, newer: Draft): String? {
        val op = older.place?.trim()
        val np = newer.place?.trim()
        if (op != null && np != null && !op.equals(np, ignoreCase = true)) return op
        val od = older.due ?: return null
        val nd = newer.due ?: return null
        if (od.date == nd.date && (od.time == null || nd.time == null || od.time == nd.time)) return null
        return com.codefathers.knot.understand.tier0.fmtDay(od.date) +
            (od.time?.let { ", " + com.codefathers.knot.understand.tier0.fmtTime(it) } ?: "")
    }

    /** The open knot this draft is about, if any. */
    fun matchOpen(d: Draft, open: List<OpenKnot>): OpenKnot? {
        val dw = words(d.title + " " + d.text)
        val mine = d.refs.map { it.value.replace(Regex("\\s"), "").lowercase() }.filter { it.length >= 4 }.toSet()
        return open.filter { k ->
            // both carry ids (Wi-Fi name, order ID, PNR) and none match: two different things, however alike the words
            val theirs = k.refs.map { it.replace(Regex("\\s"), "").lowercase() }.filter { it.length >= 4 }.toSet()
            mine.isEmpty() || theirs.isEmpty() || mine.any { it in theirs }
        }.map { k ->
            var s = maxOf(jaccard(dw, words(k.title + " " + k.text)), jaccard(words(d.title), words(k.title)))
            if (d.due != null && k.due == d.due.date) s += 0.2
            k to s
        }.filter { it.second >= 0.45 }.maxByOrNull { it.second }?.first
    }

    /**
     * The open knots a capture may be about. A chat only sees knots from the same chat (or app);
     * a picture, a PDF or a selection only sees knots that share a reference number with it.
     * This is what stops a movie ticket from "updating" a WhatsApp knot.
     */
    fun relevant(open: List<OpenKnot>, isChat: Boolean, chat: String?, source: String?, text: String): List<OpenKnot> {
        val flat = text.replace(Regex("\\s"), "")
        fun sharesRef(k: OpenKnot) = k.refs.any { it.length >= 5 && flat.contains(it.replace(Regex("\\s"), ""), ignoreCase = true) }
        return open.filter { k ->
            sharesRef(k) || (isChat && when {
                chat != null && k.chat != null -> chat.equals(k.chat, ignoreCase = true)
                else -> source != null && source == k.source
            })
        }
    }

    /** Is this open knot plausibly what the draft is about? Guards Gemma's "updates" pointer. */
    fun plausible(d: Draft, k: OpenKnot): Boolean {
        val dw = words(d.title + " " + d.text)
        val s = maxOf(jaccard(dw, words(k.title + " " + k.text)), jaccard(words(d.title), words(k.title)))
        return s >= 0.25 || k.refs.any { r -> d.refs.any { it.value.equals(r, ignoreCase = true) } }
    }

    /** Nothing new compared with the knot already tied: same day and same place. */
    fun nothingNew(d: Draft, k: OpenKnot): Boolean =
        (d.due == null || d.due.date == k.due) && (d.place == null || d.place.equals(k.place, ignoreCase = true))

    private val MONEY = setOf(CardType.Iou, CardType.Bill, CardType.Refund, CardType.Callback, CardType.Delivery)

    private fun compatible(a: CardType, b: CardType): Boolean {
        if (a == b) return true
        val loose = setOf(CardType.Task, CardType.Event, CardType.Bill, CardType.Note, CardType.Poll)
        return a in loose && b in loose
    }

    fun words(s: String): Set<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+"))
            .filter { it.length >= 2 && it !in STOP }
            .map { it.removeSuffix("s") }
            .toSet()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val inter = a.count { it in b }
        // overlap against the smaller set, so a short reminder still matches the long original;
        // but with very few words that's too generous ("DBMS record" vs "OS record"), so be strict
        return if (minOf(a.size, b.size) >= 3) inter.toDouble() / minOf(a.size, b.size)
        else inter.toDouble() / (a.size + b.size - inter)
    }

    private val STOP = setOf(
        "the", "and", "to", "of", "in", "on", "at", "is", "it", "me", "my", "we", "us", "pm", "am", "ok", "ku", "la", "ka", "ki", "ko", "for", "you", "your", "are", "all", "with", "this", "that", "will", "have", "has", "from", "our",
        "reminder", "remind", "reminding", "again", "pls", "please", "plz", "guys", "everyone", "don", "dont", "forget",
        "kindly", "once", "more", "just", "also", "only", "today", "tomorrow", "tmrw", "due", "before", "by", "submit",
        "naalaiku", "nalaiku", "kal", "da", "bro", "sir", "mam", "maam", "ellarum", "sab", "log", "hai", "iruku", "irukku",
    )
}
