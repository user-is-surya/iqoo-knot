package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.DateEngine
import com.codefathers.knot.understand.tier0.DueMention
import com.codefathers.knot.understand.tier0.Grounding

/** One knot as Gemma described it, before any checks. */
data class ModelKnot(
    /** Which message (1-based) it came from. */
    val m: Int?,
    val type: String?,
    val dir: String?,
    val title: String?,
    val who: String?,
    /** The time words, copied from the message. */
    val whenPhrase: String?,
    val where: String?,
    /** "K12" when this message changes or settles an open knot. */
    val updates: String?,
    /** The exact words of the message this knot is about, when a message holds more than one thing. */
    val quote: String? = null,
)

/**
 * Gemma reads the whole thing and says what's in it; this turns its answer into drafts,
 * checking every name, place and time phrase against the text. Dates are worked out by our
 * date engine (so we can show how), with Gemma's reading as a cross-check.
 */
object Reading {

    /** What the model should be told, before the transcript. */
    val SYSTEM = """
        You are Knot, a careful assistant on a phone. You read messages the user selected or a chat on their screen,
        and find the things worth remembering: promises (refunds, deliveries, callbacks, money lent or borrowed, tasks,
        bills) and useful details (events, venue changes, travel, Wi-Fi, places, reference numbers).
        Read the whole conversation first. Use it for context: who is speaking, what an "ok" or "done" replies to,
        and which earlier plan a message changes. Messages from "me" are the user's own.
        Each real thing appears once. Groups repeat things: reminders, "don't forget", re-posts, corrections, follow-ups.
        Give ONE knot for each thing, with the latest details, and m set to the latest message about it.
        If a thing is already in Open knots, don't make it again: set updates to its id.
        A poll is a task for the user: type poll, dir you_owe, title "Vote: <question>".
        For each thing, give:
        m: the number of the message it comes from.
        type: one of refund, delivery, callback, iou, task, bill, event, poll, travel, place, wifi, reference, contact, warranty, document, note.
        dir: "owed_to_you" when someone promised the user something; "you_owe" when the user must do or pay something,
        including promises the user made in their own messages; "none" for plain information.
        title: a short, specific English title a person would write, with names and the key detail
        (e.g. "Arjun returns ₹300 on Sunday", "DBMS record due 10 AM", "Talk moved to Seminar Hall 2"). At most 8 words.
        who: the other person or company, as written, or null.
        when: the time words exactly as written in the message (e.g. "naalaiku 10am", "in 5-7 working days"). Don't work out dates.
        where: a place exactly as written.
        quote: when one message holds more than one thing, the exact words of that message this one is about.
        updates: the open knot id like "K3" if this message changes or completes it.
        Leave out who, when, where, quote and updates when you don't have them.
        Skip greetings, jokes, and messages that only acknowledge. Never invent names, places or times.
        Reply with only JSON: {"knots":[{"m":1,"type":"...","dir":"...","title":"...","who":"...","when":"..."}]}
        If nothing is worth keeping, reply {"knots":[]}.
    """.trimIndent()

    val SCHEMA = """
        {"type":"object","additionalProperties":false,"required":["knots"],
         "properties":{"knots":{"type":"array","maxItems":6,"items":{"type":"object","additionalProperties":false,
           "required":["m","type","dir","title"],
           "properties":{
             "m":{"type":"integer"},
             "type":{"type":"string","enum":["refund","delivery","callback","iou","task","bill","event","poll","travel","place","wifi","reference","contact","warranty","document","note"]},
             "dir":{"type":"string","enum":["owed_to_you","you_owe","none"]},
             "title":{"type":"string"},
             "who":{"type":["string","null"]},
             "when":{"type":["string","null"]},
             "where":{"type":["string","null"]},
             "quote":{"type":["string","null"]},
             "updates":{"type":["string","null"]}}}}}}
    """.trimIndent()

    /** Drafts from the model's answer, checked against the transcript. */
    fun drafts(t: Transcript, knots: List<ModelKnot>, open: List<OpenKnot>, model: String, millis: Long?): List<Draft> =
        knots.mapNotNull { k -> draft(t, k, open, model, millis) }.fold(emptyList()) { acc, d -> Same.mergeInto(acc, d) }

    fun draft(t: Transcript, k: ModelKnot, open: List<OpenKnot>, model: String, millis: Long?): Draft? {
        val idx = (k.m ?: if (t.lines.size == 1) 1 else return null) - 1
        val line = t.lines.getOrNull(idx) ?: return null
        val base = line.base(t.now)
        // work on the part of the message this knot is about, if Gemma quoted it faithfully
        val part = k.quote?.trim()?.takeIf { it.length >= 4 && it.length < line.text.length && Grounding.isGrounded(it, line.text) }
        val quick = Understand.quick(part ?: line.text, base, line.fromMe, null, t.appLabel)
        if (quick.blockedReason != null) return null
        val dropped = ArrayList<String>()
        val context = listOfNotNull(t.chatTitle, line.speaker).joinToString(" ")

        val type = CardType.parse(k.type) ?: quick.type
        var dir = Direction.parse(k.dir) ?: quick.direction
        // a promise the user made in their own message is theirs to keep
        if (line.fromMe == true && quick.route.confident && quick.route.direction == Direction.YouOwe && dir == Direction.OwedToYou) dir = Direction.YouOwe
        if (!type.promise && dir != Direction.None && type != CardType.Event) dir = Direction.None

        val who = k.who?.let {
            if (Grounding.nameGrounded(it, line.text, context)) it else { dropped += "who"; null }
        } ?: line.speaker?.takeIf { it != ChatLine.ME && type.promise } ?: quick.counterparty

        val where = k.where?.let { if (Grounding.isGrounded(it, line.text)) it.trim() else { dropped += "where"; null } }

        // dates: Gemma only points at the words; our engine works out the date and shows how
        val phrase = k.whenPhrase?.takeIf { Grounding.isGrounded(it, line.text) }
        if (k.whenPhrase != null && phrase == null) dropped += "when"
        val due: DueMention? = phrase?.let { DateEngine.due(it, base) } ?: quick.due
        val dateNote: String? = if (phrase != null && due == null) "Couldn't work out \"$phrase\". Set the date by hand." else null

        val title = k.title?.trim()?.takeIf { it.length in 3..80 && '{' !in it } ?: quick.title
        val byModel = k.updates?.trim()?.removePrefix("K")?.removePrefix("k")?.toLongOrNull()?.let { id -> open.firstOrNull { it.id == id } }

        val d = quick.copy(
            type = type, direction = dir, title = title, counterparty = who, due = due,
            filledBy = model, dropped = dropped, modelMillis = millis,
            place = where, speaker = line.speaker, chatTitle = t.chatTitle, sourceIndex = idx,
            dateNote = dateNote, sourceLabel = t.appLabel,
            fullText = if (part != null) line.text else null,
        )
        // already tied? trust Gemma's pointer, else our own match
        val match = byModel ?: Same.matchOpen(d, open) ?: return d
        return d.copy(updatesKnotId = match.id, alreadyTied = Same.nothingNew(d, match))
    }

    /** Without the model: the rules' pick of the useful messages. */
    fun fallback(t: Transcript, open: List<OpenKnot> = emptyList(), limit: Int = 8): List<Draft> =
        t.lines.mapIndexed { i, l ->
            Understand.quick(l.text, l.base(t.now), l.fromMe, null, t.appLabel)
                .copy(speaker = l.speaker, chatTitle = t.chatTitle, sourceIndex = i)
        }.filter { d ->
            d.blockedReason == null && (
                t.lines.size == 1 || d.due != null || (d.type.promise && d.route.confident) ||
                    d.type in setOf(CardType.Event, CardType.Wifi, CardType.Travel, CardType.Bill, CardType.Refund)
                )
        }.fold(emptyList<Draft>()) { acc, d -> Same.mergeInto(acc, d) }
            .map { d -> Same.matchOpen(d, open)?.let { m -> d.copy(updatesKnotId = m.id, alreadyTied = Same.nothingNew(d, m)) } ?: d }
            .takeLast(limit).reversed()
}
