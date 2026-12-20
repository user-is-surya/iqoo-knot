package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.DateEngine
import com.codefathers.knot.understand.tier0.Entity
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
        You are Knot. You read a chat or text from the user's phone and pick out what they need to remember or do.

        Input: numbered lines like "[3] Sun 20 Dec, 9:41 PM, Priya: text". The part before ":" is the time and the sender.
        "me" is the user. A line that is only a person's name is a sender label: never make a knot from it.

        Output ONLY JSON: {"knots":[{"m":3,"type":"event","dir":"none","title":"...","who":"...","when":"...","where":"..."}]}
        m = the line number that holds the thing. Use the line with the details, never a name or a greeting.

        Types:
        event: appointment, meeting, class, exam, show, movie, trip plan, anything at a time or place.
        task: something the user must do (submit, bring, send, call back). dir you_owe.
        bill: money the user must pay by a date. dir you_owe.
        iou: money lent or borrowed. dir owed_to_you if they owe the user, you_owe if the user owes.
        refund, delivery, callback: something a company or person will do for the user. dir owed_to_you.
        poll: a poll the user should vote in. dir you_owe. title "Vote: <question>".
        renewal: a free trial ending, an auto-renew or autopay charge, or a return window closing. dir you_owe. title "Cancel <service> before it charges".
        travel: train, bus or flight ticket or PNR. wifi: network name and password. reference: an ID worth keeping.
        place: an address. contact: a phone number with who it is. document: hall ticket, invoice, certificate.
        note: only when nothing above fits and there is no time.

        Rules:
        - One knot per real thing. Reminders, re-posts and "don't forget" repeat an earlier thing: give it once, with the latest details.
        - If an Open knot is the same thing, set "updates" to its id like "K3". Otherwise leave updates out.
        - title: short and specific, max 8 words, in English, with the key name, place or amount.
        - when: copy the time words exactly as written ("12 pm this sunday", "naalaiku 10am"). Do not work out dates.
        - where and who: copy exactly as written. Never invent anything.
        - quote: if one line holds two things, the exact words for this one.
        - Tamil and other Indian scripts: -ணும், -வேண்டும், -ना है, -ాలి mean it must be done (task). ரீஃபண்ட், திருப்பி அனுப்பப்படும் = refund.
          கட்டணம், பில், வாடகை = bill. Keep "when" in the script it was written in.
        - Skip greetings, jokes, "ok", stickers and things already done.
        - If nothing is worth keeping: {"knots":[]}
        - Only if the input says "Catch-up: yes": after knots, add "digest": up to 3 short lines on what the group decided or changed,
          each with the line number m, e.g. "digest":[{"m":7,"say":"Lab moved to Monday"}]. Plain facts from the chat only.

        Examples (made up, only to show the format; never copy their names, places or times):
        [1] Sun 20 Dec, 11:02 AM, Amma: doc appointment at 12 pm this sunday, Apollo Vanagaram
        {"knots":[{"m":1,"type":"event","dir":"none","title":"Doctor appointment at Apollo","when":"12 pm this sunday","where":"Apollo Vanagaram"}]}

        [1] PVR Grand Galada  AVATAR: FIRE AND ASH (UA)  Sat, 19 Dec | 07:15 PM  Screen 4  F12, F13  Booking ID: WJ7KQ2
        {"knots":[{"m":1,"type":"event","dir":"none","title":"Avatar: Fire and Ash at PVR Grand Galada","when":"Sat, 19 Dec | 07:15 PM","where":"PVR Grand Galada"}]}

        [1] Sat 19 Dec, 8:05 PM, Kavin: திங்கள்கிழமைக்குள் அசைன்மென்ட் அனுப்பணும், மறக்காதே
        {"knots":[{"m":1,"type":"task","dir":"you_owe","title":"Send the assignment","when":"திங்கள்கிழமைக்குள்"}]}

        [1] Fri 18 Dec, 8:00 PM, Rahul: DBMS record tomorrow 10am
        [2] Fri 18 Dec, 8:01 PM, Rahul
        [3] Fri 18 Dec, 10:30 PM, Priya: Reminder guys!! DBMS record tmrw 10am dont forget
        [4] Fri 18 Dec, 10:31 PM, Priya: POLL: Farewell venue? Beach Rooftop
        {"knots":[{"m":3,"type":"task","dir":"you_owe","title":"Submit DBMS record","when":"tmrw 10am"},{"m":4,"type":"poll","dir":"you_owe","title":"Vote: Farewell venue"}]}
    """.trimIndent()

    val SCHEMA = """
        {"type":"object","additionalProperties":false,"required":["knots"],
         "properties":{"knots":{"type":"array","maxItems":6,"items":{"type":"object","additionalProperties":false,
           "required":["m","type","dir","title"],
           "properties":{
             "m":{"type":"integer"},
             "type":{"type":"string","enum":["refund","delivery","callback","iou","task","bill","event","poll","renewal","travel","place","wifi","reference","contact","warranty","document","note"]},
             "dir":{"type":"string","enum":["owed_to_you","you_owe","none"]},
             "title":{"type":"string"},
             "who":{"type":["string","null"]},
             "when":{"type":["string","null"]},
             "where":{"type":["string","null"]},
             "quote":{"type":["string","null"]},
             "updates":{"type":["string","null"]}}}},
           "digest":{"type":"array","maxItems":3,"items":{"type":"object","additionalProperties":false,"required":["m","say"],
             "properties":{"m":{"type":"integer"},"say":{"type":"string"}}}}}}
    """.trimIndent()

    private val MONEY_WORDS = Regex("""(?i)\b(?:pay|paid|owe|owes|back|return|money|rupees?|rs)\b|₹""")

    /** Drafts from the model's answer, checked against the transcript. */
    fun drafts(t: Transcript, knots: List<ModelKnot>, open: List<OpenKnot>, model: String, millis: Long?): List<Draft> =
        knots.mapNotNull { k -> draft(t, k, open, model, millis) }.fold(emptyList()) { acc, d -> Same.mergeInto(acc, d) }

    fun draft(t: Transcript, k: ModelKnot, open: List<OpenKnot>, model: String, millis: Long?): Draft? {
        val idx = lineFor(t, k) ?: return null
        val line = t.lines[idx]
        val base = line.base(t.now)
        // work on the part of the message this knot is about, if Gemma quoted it faithfully
        val part = k.quote?.trim()?.takeIf { it.length >= 4 && it.length < line.text.length && Grounding.isGrounded(it, line.text) }
        val quick = Understand.quick(part ?: line.text, base, line.fromMe, null, t.appLabel)
        if (quick.blockedReason != null) return null
        val dropped = ArrayList<String>()
        val context = listOfNotNull(t.chatTitle, line.speaker).joinToString(" ")

        var type = CardType.parse(k.type) ?: quick.type
        var dir = Direction.parse(k.dir) ?: quick.direction
        // a promise the user made in their own message is theirs to keep
        if (line.fromMe == true && quick.route.confident && quick.route.direction == Direction.YouOwe && dir == Direction.OwedToYou) dir = Direction.YouOwe
        // and someone else saying "I'll pay you back 300" owes the user, whatever Gemma guessed
        // (only for the knot about the money: "submit lab record" on the same line stays a task)
        val aboutMoney = type == CardType.Iou || listOfNotNull(k.title, k.quote).any { MONEY_WORDS.containsMatchIn(it) }
        // the small model often files a refund as a bill, or an IOU, delivery or callback as a plain task,
        // mostly in Indian languages; when the rules found a clear cue word for the specific kind, that wins
        val cue = quick.route
        val generic = setOf(CardType.Task, CardType.Note)
        val rulesKnowBetter = cue.confident && cue.type != type && when (cue.type) {
            CardType.Refund -> type in generic || type == CardType.Bill
            CardType.Iou -> aboutMoney && (type in generic || type == CardType.Bill)
            CardType.Delivery, CardType.Callback -> type in generic || type == CardType.Event
            CardType.Bill, CardType.Renewal -> type in generic
            // a Wi-Fi name with a password is unmistakable (the model has filed it as Travel)
            CardType.Wifi -> quick.entities.any { it.kind == Entity.Kind.WifiPassword }
            else -> false
        }
        if (rulesKnowBetter) { type = cue.type; dir = cue.direction }
        val theyOwe = line.fromMe == false && aboutMoney && quick.route.confident && quick.route.type == CardType.Iou &&
            quick.route.direction == Direction.OwedToYou && (type != CardType.Iou || dir != Direction.OwedToYou)
        if (theyOwe) { type = CardType.Iou; dir = Direction.OwedToYou }
        // a friend paying you back is an IOU; "refund" is for shops, and they send order or UPI numbers
        val fromAPerson = line.speaker != null && line.speaker != ChatLine.ME
        if (type == CardType.Refund && fromAPerson && quick.route.type != CardType.Refund &&
            quick.entities.none { it.kind == Entity.Kind.OrderId || it.kind == Entity.Kind.UpiRef }
        ) type = CardType.Iou
        // "your refund has been credited" is the money arriving, not a new refund to wait for
        if (type == CardType.Refund && com.codefathers.knot.understand.tier0.RulesRouter.alreadyBack(line.text)) { type = CardType.Reference; dir = Direction.None }
        if (!type.promise && dir != Direction.None && type != CardType.Event) dir = Direction.None

        val who = k.who?.let {
            if (Grounding.nameGrounded(it, line.text, context)) it else { dropped += "who"; null }
        } ?: line.speaker?.takeIf { it != ChatLine.ME && type.promise } ?: quick.counterparty

        val where = k.where?.let { if (Grounding.isGrounded(it, line.text)) it.trim() else { dropped += "where"; null } }

        // dates: Gemma only points at the words; our engine works out the date and shows how
        val phrase = k.whenPhrase?.takeIf { Grounding.isGrounded(it, line.text) }
        if (k.whenPhrase != null && phrase == null) dropped += "when"
        val fromPhrase = phrase?.let { DateEngine.due(it, base) }
        // Gemma sometimes points at "20-12-2026" and leaves out "Dep 13:40" further along: same day, keep the time
        val due: DueMention? = when {
            fromPhrase == null -> quick.due
            fromPhrase.time == null && quick.due?.date == fromPhrase.date && quick.due.time != null -> quick.due
            else -> fromPhrase
        }
        val dateNote: String? = if (phrase != null && due == null) "Couldn't work out \"$phrase\". Set the date by hand." else null

        // a title Gemma wrote for the wrong kind ("Pay Arjun 300") would contradict the card
        val title = if (theyOwe || rulesKnowBetter) Understand.defaultTitle(type, dir, who, null, emptyList(), line.text)
        else k.title?.trim()?.takeIf { it.length in 3..80 && '{' !in it }
            ?.takeIf { Grounding.titleGrounded(it, line.text, context) } ?: run { if (k.title != null) dropped += "title"; quick.title }
        // everything Gemma pointed at is missing from the text: it made this one up
        val anchors = listOfNotNull(k.whenPhrase, k.where, k.who, k.quote).size
        if (anchors >= 2 && dropped.count { it in setOf("when", "where", "who") } + (if (k.quote != null && part == null) 1 else 0) >= anchors) return null
        val pointed = k.updates?.trim()?.removePrefix("K")?.removePrefix("k")?.toLongOrNull()?.let { id -> open.firstOrNull { it.id == id } }

        // "pay you back 300 ... also the lab record is due Monday": the 300 belongs to the money knot,
        // not to the lab record read from the same line
        val moneyKind = type in setOf(CardType.Iou, CardType.Bill, CardType.Refund, CardType.Renewal)
        val amount = quick.amountPaise?.takeIf { part != null || moneyKind || aboutMoney }
        val d = quick.copy(
            type = type, direction = dir, title = title, counterparty = who, due = due, amountPaise = amount,
            filledBy = model, dropped = dropped, modelMillis = millis,
            place = where, speaker = line.speaker, chatTitle = t.chatTitle, sourceIndex = idx,
            dateNote = dateNote, sourceLabel = t.appLabel,
            fullText = if (part != null) line.text else null,
        )
        // already tied? Gemma's pointer if it holds up, else our own match
        val byModel = pointed?.takeIf { Same.plausible(d, it) }
        val match = byModel ?: Same.matchOpen(d, open) ?: return d
        return d.copy(updatesKnotId = match.id, alreadyTied = Same.nothingNew(d, match))
    }

    /**
     * The line a knot comes from. Gemma's m, unless that line doesn't hold the words Gemma quoted
     * (it sometimes points at the sender's name above a message): then the nearest line that does.
     */
    fun lineFor(t: Transcript, k: ModelKnot): Int? {
        if (t.lines.isEmpty()) return null
        val m = (k.m ?: if (t.lines.size == 1) 1 else 0) - 1
        val anchors = listOfNotNull(k.quote, k.whenPhrase, k.where).map { it.trim() }.filter { it.length >= 3 }
        fun holds(i: Int) = anchors.all { Grounding.isGrounded(it, t.lines[i].text) }
        fun thin(i: Int) = t.lines[i].text.trim().split(Regex("\\s+")).size <= 3 && t.lines[i].text.none { it.isDigit() }
        if (m in t.lines.indices && (anchors.isEmpty() && !thin(m) || anchors.isNotEmpty() && holds(m))) return m
        val order = t.lines.indices.sortedBy { if (m in t.lines.indices) kotlin.math.abs(it - m) + (if (it < m) 0.5 else 0.0) else it.toDouble() }
        if (anchors.isNotEmpty()) order.firstOrNull { holds(it) }?.let { return it }
        // no anchors: the next real message after a name label
        if (m in t.lines.indices) order.firstOrNull { it >= m && !thin(it) }?.let { return it }
        return m.takeIf { it in t.lines.indices }
    }

    /**
     * A promise between two people names the other one: when the text doesn't ("I'll return your 500
     * tomorrow" from Ravi), the person who wrote it is the other side. Never the user, never a notice.
     */
    fun withSenderAsParty(d: Draft, speaker: String?): Draft {
        if (d.counterparty != null || speaker == null || speaker == ChatLine.ME) return d
        if (d.type !in setOf(CardType.Iou, CardType.Task, CardType.Callback) || d.direction == com.codefathers.knot.knots.Direction.None) return d
        return d.copy(counterparty = speaker, title = Understand.defaultTitle(d.type, d.direction, speaker, d.amountPaise, d.entities, d.text))
    }

    /** Without the model: the rules' pick of the useful messages. */
    fun fallback(t: Transcript, open: List<OpenKnot> = emptyList(), limit: Int = 8): List<Draft> =
        t.lines.mapIndexed { i, l ->
            Understand.quick(l.text, l.base(t.now), l.fromMe, null, t.appLabel)
                .copy(speaker = l.speaker, chatTitle = t.chatTitle, sourceIndex = i)
                .let { d -> withSenderAsParty(d, l.speaker) }
        }.filter { d ->
            d.blockedReason == null && (
                t.lines.size == 1 || d.due != null || (d.type.promise && d.route.confident) ||
                    d.type in setOf(CardType.Event, CardType.Wifi, CardType.Travel, CardType.Bill, CardType.Refund)
                )
        }.fold(emptyList<Draft>()) { acc, d -> Same.mergeInto(acc, d) }
            .map { d -> Same.matchOpen(d, open)?.let { m -> d.copy(updatesKnotId = m.id, alreadyTied = Same.nothingNew(d, m)) } ?: d }
            .takeLast(limit).reversed()
}
