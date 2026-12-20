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
    /** A plan change: the old place or time, copied from the chat ("Lab 2", "10am"). */
    val was: String? = null,
)

/**
 * Gemma reads the whole thing and says what's in it; this turns its answer into drafts,
 * checking every name, place and time phrase against the text. Dates are worked out by our
 * date engine (so we can show how), with Gemma's reading as a cross-check.
 */
object Reading {

    /** What the model should be told, before the transcript. */
    val SYSTEM = """
        You are Knot. You read a chat or text from the user's phone and pick out only what they need to remember or do.

        Input: numbered lines like "[3] Sun 20 Dec, 9:41 PM, Priya: text". The part before ":" is the time and the sender.
        "me" is the user. A line that is only a person's name is a sender label: never make a knot from it.

        Output ONLY JSON: {"knots":[{"m":3,"type":"event","dir":"none","title":"...","who":"...","when":"...","where":"...","quote":"..."}]}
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
        note: only for a single text, never in a chat.

        In a chat with many messages, keep ONLY these:
        - a deadline or task someone promised or was given ("submit by Monday", "I'll send it tonight").
        - a plan change: a time, day or venue that changed. Give the new value in when/where and the old one in "was".
        - money owed either way, with the amount.
        - an event with a day or time and a place, or an announcement with a written date and time (a test, an exam, a deadline).
        - a poll the user has NOT voted in yet. A poll line that says "you voted" is done: skip it.
        Any message with a written date and time in it (like "Date: 19-12-2026, 8:00 AM - 3:00 PM") must give a knot.
        The newest messages, at the end, matter most.
        Never make a knot from: a date said in passing ("see you tomorrow", "yesterday was fun", "happy birthday"),
        greetings, jokes, "ok", stickers, things already done, old news that was forwarded, or the app's own labels
        (Today, Yesterday, 12/12/2026, message times). A date alone is not a reason to save anything.

        Rules:
        - One knot per real thing. Reminders, re-posts and "don't forget" repeat an earlier thing: give it once, with the latest details.
        - If an Open knot is the same thing, set "updates" to its id like "K3". Otherwise leave updates out.
        - title: short and specific, max 8 words, in English, with the key name, place or amount.
        - who: the sender of that line, or the person the money or task is with.
        - quote: the exact words of that line this knot is about, with its time and amount.
        - when: copy the time words exactly as written ("12 pm this sunday", "naalaiku 10am"). Do not work out dates.
          If the line has a written date, copy it with the day and time ("Saturday, 19-12-2026, 8:00 AM - 3:00 PM").
        - title: never the sender's name. Say what it is ("Aptitude test 2, online").
        - where, who and was: copy exactly as written. Never invent anything.
        - Tamil and other Indian scripts: -ணும், -வேண்டும், -ना है, -ాలి mean it must be done (task). ரீஃபண்ட், திருப்பி அனுப்பப்படும் = refund.
          கட்டணம், பில், வாடகை = bill. Keep "when" in the script it was written in.
        - If nothing is worth keeping: {"knots":[]}. That is a good answer for plain chit-chat.
        - Only if the input says "Catch-up: yes": after knots, add "digest": up to 3 short lines on what the group decided or changed,
          each with the line number m, e.g. "digest":[{"m":7,"say":"Lab moved to Monday"}]. Plain facts from the chat only.

        Examples (made up, only to show the format; never copy their names, places or times):
        [1] Sun 20 Dec, 11:02 AM, Amma: doc appointment at 12 pm this sunday, Apollo Vanagaram
        {"knots":[{"m":1,"type":"event","dir":"none","title":"Doctor appointment at Apollo","who":"Amma","when":"12 pm this sunday","where":"Apollo Vanagaram"}]}

        [1] PVR Grand Galada  AVATAR: FIRE AND ASH (UA)  Sat, 19 Dec | 07:15 PM  Screen 4  F12, F13  Booking ID: WJ7KQ2
        {"knots":[{"m":1,"type":"event","dir":"none","title":"Avatar: Fire and Ash at PVR Grand Galada","when":"Sat, 19 Dec | 07:15 PM","where":"PVR Grand Galada"}]}

        [1] Sat 19 Dec, 8:05 PM, Kavin: திங்கள்கிழமைக்குள் அசைன்மென்ட் அனுப்பணும், மறக்காதே
        {"knots":[{"m":1,"type":"task","dir":"you_owe","title":"Send the assignment","who":"Kavin","when":"திங்கள்கிழமைக்குள்"}]}

        [1] Fri 18 Dec, 8:00 PM, Rahul: DBMS record tomorrow 10am
        [2] Fri 18 Dec, 8:01 PM, Rahul
        [3] Fri 18 Dec, 8:02 PM, Kavya: ok see you all tomorrow
        [4] Fri 18 Dec, 10:30 PM, Priya: Reminder guys!! DBMS record tmrw 10am dont forget
        [5] Fri 18 Dec, 10:40 PM, Sir: Viva moved from Lab 2 to Seminar Hall, Monday 2 pm
        [6] Fri 18 Dec, 10:45 PM, Arun: you owe me 250 for the cake
        [7] Fri 18 Dec, 10:50 PM, Priya: POLL: Farewell venue? Beach Rooftop
        {"knots":[{"m":4,"type":"task","dir":"you_owe","title":"Submit DBMS record","who":"Priya","when":"tmrw 10am","quote":"DBMS record tmrw 10am"},{"m":5,"type":"event","dir":"none","title":"Viva at Seminar Hall","who":"Sir","when":"Monday 2 pm","where":"Seminar Hall","was":"Lab 2"},{"m":6,"type":"iou","dir":"you_owe","title":"Pay Arun 250 for the cake","who":"Arun","quote":"you owe me 250 for the cake"},{"m":7,"type":"poll","dir":"you_owe","title":"Vote: Farewell venue"}]}

        [1] Sat 19 Dec, 9:10 PM, Divya: happy birthday da!! 🎉
        [2] Sat 19 Dec, 9:12 PM, me: thanks! see you on monday
        [3] Sat 19 Dec, 9:15 PM, Karthik: yesterday's match was crazy
        {"knots":[]}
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
             "was":{"type":["string","null"]},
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
        // "Today", "12/12/2026", "9:41 pm": the chat app's labels, never a knot
        if (ChatLayout.isUiStamp(line.text)) return null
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
        // "500 bhej dena, Sunday ko wapas kar dunga" filed as a plain task: it is money to give back,
        // so it's an IOU with the amount (the way it points stays as read, from the writer's side)
        if (!theyOwe && type in generic && aboutMoney && quick.route.type == CardType.Iou && quick.amountPaise != null) {
            type = CardType.Iou
            if (dir == Direction.None) dir = quick.route.direction
        }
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
        // a date written out in full on the line ("19-12-2026"), even one that has passed
        val written = quick.dates.firstOrNull { it.kind == DueMention.Kind.Absolute }
        val due: DueMention? = when {
            fromPhrase == null -> quick.due ?: written?.takeIf { type == CardType.Event || type == CardType.Travel }
            fromPhrase.time == null && quick.due?.date == fromPhrase.date && quick.due.time != null -> quick.due
            // "Date: Saturday, 19-12-2026" and Gemma copied only "Saturday" (or only "8:00 AM"):
            // the date written in full on that line wins over a weekday worked out from today
            // (only when it is the same mention: an invoice date elsewhere on the line doesn't move "by Monday")
            fromPhrase.kind != DueMention.Kind.Absolute && written != null && written.date != fromPhrase.date &&
                (written.phrase.contains(phrase!!.trim(), ignoreCase = true) ||
                    fromPhrase.kind == DueMention.Kind.TimeOnly && written.time == fromPhrase.time) ->
                if (written.time == null && fromPhrase.time != null) written.copy(time = fromPhrase.time, endTime = fromPhrase.endTime) else written
            else -> fromPhrase
        }
        val dateNote: String? = if (phrase != null && due == null) "Couldn't work out \"$phrase\". Set the date by hand." else null

        // a title Gemma wrote for the wrong kind ("Pay Arjun 300") would contradict the card
        val title = if (theyOwe || rulesKnowBetter) Understand.defaultTitle(type, dir, who, null, emptyList(), line.text)
        else k.title?.trim()?.takeIf { it.length in 3..80 && '{' !in it }
            ?.takeIf { Grounding.titleGrounded(it, line.text, context) } ?: run { if (k.title != null) dropped += "title"; quick.title }
        // everything Gemma pointed at is missing from the text: it made this one up
        val anchors = listOfNotNull(k.whenPhrase, k.where, k.who, k.quote).size
        val quoteMissing = k.quote != null && !Grounding.isGrounded(k.quote.trim(), line.text)
        if (anchors >= 2 && dropped.count { it in setOf("when", "where", "who") } + (if (quoteMissing) 1 else 0) >= anchors) return null
        val pointed = k.updates?.trim()?.removePrefix("K")?.removePrefix("k")?.toLongOrNull()?.let { id -> open.firstOrNull { it.id == id } }

        // "pay you back 300 ... also the lab record is due Monday": the 300 belongs to the money knot,
        // not to the lab record read from the same line
        val moneyKind = type in setOf(CardType.Iou, CardType.Bill, CardType.Refund, CardType.Renewal)
        val amount = quick.amountPaise?.takeIf { part != null || moneyKind || aboutMoney }
        // a plan change: the old place or time must be in the chat too, or it isn't shown
        val was = k.was?.trim()?.takeIf { it.length >= 2 }?.let { w ->
            if (Grounding.isGrounded(w, line.text) || t.lines.any { Grounding.isGrounded(w, it.text) }) w else { dropped += "was"; null }
        }
        // "Shivani Ma'am, Class Advisor Ma'am 📣" is who said it, not what it is
        val named = if (senderLike(title, line)) Understand.defaultTitle(type, dir, who, null, quick.entities, withoutSender(line.text, line.speaker)) else title
        val d = quick.copy(
            type = type, direction = dir, title = named, counterparty = who, due = due, amountPaise = amount,
            filledBy = model, dropped = dropped, modelMillis = millis,
            place = where, speaker = line.speaker, chatTitle = t.chatTitle, sourceIndex = idx,
            dateNote = dateNote, sourceLabel = t.appLabel,
            fullText = if (part != null) line.text else null,
            replaces = was ?: if (CHANGE.containsMatchIn(line.text)) changeFrom(line.text) else null,
        )
        if (isGroupRead(t) && !worthInAChat(d, line)) return null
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
    fun fallback(t: Transcript, open: List<OpenKnot> = emptyList(), limit: Int = 8): List<Draft> {
        val group = isGroupRead(t)
        val picked = t.lines.mapIndexedNotNull { i, l ->
            if (group && ChatLayout.isUiStamp(l.text)) return@mapIndexedNotNull null
            val body = if (group) withoutSender(l.text, l.speaker) else l.text
            val d = Understand.quick(body, l.base(t.now), l.fromMe, null, t.appLabel)
                .copy(speaker = l.speaker, chatTitle = t.chatTitle, sourceIndex = i)
                .let { d -> withSenderAsParty(d, l.speaker) }
            if (d.blockedReason != null) return@mapIndexedNotNull null
            if (!group) {
                // one text the user picked: show what the rules make of it
                val keep = t.lines.size == 1 || d.due != null || (d.type.promise && d.route.confident) ||
                    d.type in setOf(CardType.Event, CardType.Wifi, CardType.Travel, CardType.Bill, CardType.Refund)
                return@mapIndexedNotNull d.takeIf { keep }
            }
            groupPick(d, l)
        }
        val merged = foldChanges(picked.fold(emptyList<Draft>()) { acc, d -> Same.mergeInto(acc, d) })
        return merged
            .map { d -> Same.matchOpen(d, open)?.let { m -> d.copy(updatesKnotId = m.id, alreadyTied = Same.nothingNew(d, m)) } ?: d }
            .takeLast(limit).reversed()
    }

    // ---------- chats: what is worth keeping ----------

    /** A chat with more than one message: dates on their own mean nothing here. */
    // a chat screen, even with one message in view (a poll, an announcement): read it as a chat
    fun isGroupRead(t: Transcript) = t.isChat

    /** Someone committing to, or being given, something to do. */
    private val COMMIT = Regex(
        "(?i)\\b(?:submit(?:ted|ting)?|submission|send|bring|pay|repay|return|give|deposit|transfer|finish|complete|upload|" +
            "register|apply|book|renew|prepare|due|deadline|last date|have to|has to|need to|needs to|must|should|" +
            "don'?t forget|do not forget|remember to|make sure|i'?ll|i will|we will|we'?ll|will (?:be|send|pay|give|bring|do|share|come|return)|" +
            "assign(?:ed|ment)?|owe|owes|borrowed|lent|karna|karo|kar dena|dena|bhejna|bhej|lana|pannanum|panna|anuppanum|" +
            "anuppu|kudukanum|kudu|kondu vaa|varanum)\\b|ணும்|வேண்டும்|ना है|नी है|ాలి|ണം|ಬೇಕು|তে হবে",
    )

    /** A plan that moved or changed. */
    private val CHANGE = Regex(
        "(?i)\\b(?:changed?|shifted|moved|postponed|preponed|rescheduled|cancel(?:l)?ed|new (?:venue|time|date|room)|" +
            "instead of|venue is|venue:|now at|now in|now on)\\b",
    )

    /** "moved from Lab 2 to Seminar Hall": the old value. */
    private val FROM_TO = Regex("(?i)\\bfrom\\s+(.{2,30}?)\\s+to\\s+(.{2,40}?)(?=\\s+(?:for|on|at|by|tomorrow|today|tmrw)\\b|[,.!]|$)")
    /** "changed to Seminar Hall 2", "shifted to LH 3": the new place, when it isn't a day or time. */
    private val CHANGED_TO = Regex("\\b(?:[Cc]hanged|[Ss]hifted|[Mm]oved)\\s+to\\s+([A-Z0-9][\\p{L}0-9'&.-]*(?:\\s+[A-Z0-9][\\p{L}0-9'&.-]*){0,4})")

    /** An event worth a card on its own: something that happens, not just a day. */
    private val EVENT_CUE = Regex(
        "(?i)\\b(?:exam|test|class|lab|meeting|meet|session|viva|seminar|talk|workshop|presentation|interview|party|function|" +
            "wedding|match|trip|appointment|practical|review|fest|event|reunion|dinner|lunch|show|movie|ceremony)\\b",
    )

    /** Plain chit-chat: a greeting or a passing "see you tomorrow". Never a knot unless money or a promise is in it. */
    private val CHITCHAT = Regex(
        "(?i)^\\W*(?:ok(?:ay)?|k|done|sure|thanks?|thank you|ty|haha+|lol|good (?:morning|night|evening|afternoon)|gn|gm|bye|" +
            "see (?:you|u|ya)|cya|ttyl|talk (?:to you )?later|happy birthday|hbd|congrats|congratulations|wow|nice|super|" +
            "yesterday was|today was|what about|anyone|enna|seri|sari|accha|achha)\\b[^\\d₹]{0,60}$",
    )

    fun chitChat(text: String) = CHITCHAT.matches(text.trim()) && !COMMIT.containsMatchIn(text)

    /** The old value in a change message, when it says "from X to Y". */
    private fun changeFrom(text: String): String? = FROM_TO.find(text)?.groupValues?.get(1)?.trim()?.trimEnd(',', '.')

    /** The rules' conservative pick for one chat message: never a bare date. */
    private fun groupPick(d: Draft, l: ChatLine): Draft? {
        // without a "Shivani Ma'am 📣" label up front, so a title made from it isn't someone's name
        val text = withoutSender(l.text, l.speaker)
        if (l.poll != null) {
            // a poll the user already voted in, or one whose question we couldn't read, is nothing to do
            if (!openPoll(l.poll)) return null
            return d.copy(type = CardType.Poll, direction = Direction.YouOwe, title = "Vote: ${l.poll.question}".take(60))
        }
        if (chitChat(text)) return null
        val money = d.amountPaise != null && d.route.confident && d.type in setOf(CardType.Iou, CardType.Bill, CardType.Refund)
        if (money) return d
        // concrete details are worth keeping even without a date
        if (d.type == CardType.Wifi && d.entities.any { it.kind == Entity.Kind.WifiPassword }) return d
        if (d.type == CardType.Travel && d.entities.any { it.kind == Entity.Kind.Pnr }) return d
        if (CHANGE.containsMatchIn(text)) {
            val place = d.place ?: newPlace(text, d)
            if (d.due != null || place != null) {
                val type = if (d.type.promise) d.type else CardType.Event
                return d.copy(
                    type = type, direction = if (type.promise) d.direction else Direction.None,
                    place = place, replaces = changeFrom(text), title = changeTitle(text, place, d.title),
                )
            }
        }
        // an announcement with a date written out ("Date: Saturday, 19-12-2026, 8:00 AM - 3:00 PM") always counts
        val written = d.dates.firstOrNull { it.kind == DueMention.Kind.Absolute }
        if (written != null && (written.time != null || EVENT_CUE.containsMatchIn(text))) {
            val task = COMMIT.containsMatchIn(text) && !EVENT_CUE.containsMatchIn(text)
            val type = if (task) CardType.Task else CardType.Event
            return d.copy(type = type, direction = if (task) Direction.YouOwe else Direction.None, due = written,
                title = if (d.type == CardType.Event || d.type == CardType.Task) d.title else Understand.defaultTitle(type, Direction.None, null, null, d.entities, text))
        }
        if (d.due == null) return null
        if (COMMIT.containsMatchIn(text)) {
            // a commitment with a date is something to do, unless it is plainly an event (an exam, a meeting)
            val event = d.type == CardType.Event && EVENT_CUE.containsMatchIn(text)
            if (!d.type.promise && !event) return d.copy(type = CardType.Task, direction = Direction.YouOwe)
            return d
        }
        // an event with a day and a place
        if (d.place != null && (d.type == CardType.Event || EVENT_CUE.containsMatchIn(text))) {
            return d.copy(type = CardType.Event, direction = Direction.None)
        }
        return null
    }

    private val POLL_ASK = Regex("(?i)\\b(?:vote|poll|select one)\\b")
    private val VOTED = Regex("(?i)\\byou voted\\b")

    /** A poll still worth a knot: the user hasn't voted, and it has a real question and options. */
    fun openPoll(p: PollInfo): Boolean {
        if (p.options.any { it.mine }) return false
        if (p.options.size < 2) return false
        val q = p.question.trim()
        return q.length >= 3 && q != "Poll" && !ChatLayout.isUiStamp(q)
    }

    // "Shivani Ma'am, Class Advisor Ma'am 📣": how people title themselves in college and office groups
    private val HONORIFIC_NAME = Regex(
        "^\\s*~?\\s*[\\p{L}][\\p{L} .'’,~-]{0,50}\\b(?:ma'?am|ma’am|mam|madam|sir|miss|teacher|advisor|hod|admin|principal)\\b[^\\p{L}\\p{N}]*",
        RegexOption.IGNORE_CASE,
    )

    /** True when [title] is only a sender's name: the line's speaker, or a "Name Ma'am" label. */
    fun senderLike(title: String, l: ChatLine): Boolean {
        val bare = title.filter { it.isLetter() || it == ' ' }.trim().lowercase()
        if (bare.isEmpty()) return true
        val speaker = l.speaker?.takeIf { it != ChatLine.ME }?.filter { it.isLetter() || it == ' ' }?.trim()?.lowercase()
        if (speaker != null && (bare == speaker || speaker.startsWith(bare))) return true
        val m = HONORIFIC_NAME.find(title)?.takeIf { nameCase(it.value) } ?: return false
        if (title.substring(m.range.last + 1).any { it.isLetterOrDigit() }) return false
        // "Meet HOD Sir" is a task; a label has a comma or an emoji in it ("Shivani Ma'am, Class Advisor Ma'am 📣")
        return labelMark(title)
    }

    /**
     * The message without a sender label read into its first words ("Shivani Ma'am 📣 Aptitude test on..."),
     * so the rules don't title a card with someone's name. The text is unchanged when it doesn't start with one.
     */
    fun withoutSender(text: String, speaker: String?): String {
        speaker?.takeIf { it != ChatLine.ME && it.length >= 3 }?.let { s ->
            if (text.startsWith(s, ignoreCase = true)) {
                val rest = text.substring(s.length).trimStart { !it.isLetterOrDigit() }
                if (rest.length >= 8) return rest
            }
        }
        val m = HONORIFIC_NAME.find(text)?.takeIf { nameCase(it.value) && labelMark(it.value) } ?: return text
        val rest = text.substring(m.range.last + 1).trimStart { !it.isLetterOrDigit() }
        // only when the name is followed by a real message
        return if (rest.length >= 8 && m.value.length <= 60) rest else text
    }

    /** How a name label sets itself apart from a message: a comma, a colon, a line break or an emoji. */
    private fun labelMark(s: String): Boolean = s.any { c ->
        c == ',' || c == ':' || c == '\n' ||
            Character.getType(c) == Character.SURROGATE.toInt() || Character.getType(c) == Character.OTHER_SYMBOL.toInt()
    }

    /** "Shivani Ma'am, Class Advisor Ma'am": a few words, each starting with a capital. "Submit it to HOD sir" isn't. */
    private fun nameCase(s: String): Boolean {
        val words = s.split(Regex("[^\\p{L}'’]+")).filter { w -> w.any { it.isLetter() } }
        return words.size in 1..6 && words.all { w -> w.first().isUpperCase() || w.lowercase() in setOf("sir", "ma'am", "ma’am", "mam", "madam") }
    }

    /** "DBMS exam venue changed from LH1 to Seminar Hall 2" -> "DBMS exam at Seminar Hall 2". */
    private fun changeTitle(text: String, place: String?, fallback: String): String {
        val at = CHANGE.find(text)?.range?.first ?: return fallback
        var subject = text.substring(0, at).trim()
        repeat(4) { subject = subject.replace(SUBJECT_TAIL, "").trim().trimEnd(',', ':', '-', '.').trim() }
        subject = subject.substringAfterLast(". ").substringAfterLast("! ").take(40).trim()
        val ok = subject.length >= 3 && subject.any(Char::isLetter)
        return when {
            ok && place != null -> "$subject at $place"
            ok -> "$subject moved"
            place != null -> "Now at $place"
            else -> fallback
        }
    }

    private val SUBJECT_TAIL = Regex("(?i)(?:\\b(?:venue|time|timing|date|place|room|is|has|have|been|was|got|the|of|for|guys|all)|[!.,:-])$")

    private fun newPlace(text: String, d: Draft): String? {
        val m = (CHANGED_TO.find(text)?.groupValues?.get(1) ?: FROM_TO.find(text)?.groupValues?.get(2))
            ?.trim()?.trimEnd('.', ',') ?: return null
        // "moved to Monday" or "shifted to 4 pm" is a new time, not a place
        if (m.isEmpty() || DateEngine.findAll(m, d.base).isNotEmpty() || m.first().isDigit()) return null
        return m.takeIf { it.length >= 3 }
    }

    /**
     * After Gemma read a chat: a message with a date written out in full and a time (a test, an exam, a
     * deadline) that Gemma left out still gets a card from the rules. The small model sometimes skips
     * a long announcement for a shorter line near it.
     */
    fun missed(t: Transcript, shown: List<Draft>, open: List<OpenKnot> = emptyList()): List<Draft> {
        if (!isGroupRead(t)) return emptyList()
        val covered = shown.map { it.sourceIndex }.toSet()
        return t.lines.mapIndexedNotNull { i, l ->
            if (i in covered || l.poll != null || ChatLayout.isUiStamp(l.text)) return@mapIndexedNotNull null
            val body = withoutSender(l.text, l.speaker)
            val dates = DateEngine.findAll(body, l.base(t.now))
            if (dates.none { it.kind == DueMention.Kind.Absolute && it.time != null }) return@mapIndexedNotNull null
            val d = Understand.quick(body, l.base(t.now), l.fromMe, null, t.appLabel)
                .copy(speaker = l.speaker, chatTitle = t.chatTitle, sourceIndex = i)
            if (d.blockedReason != null) return@mapIndexedNotNull null
            groupPick(d, l)?.let { p -> Same.matchOpen(p, open)?.let { m -> p.copy(updatesKnotId = m.id, alreadyTied = Same.nothingNew(p, m)) } ?: p }
        }.takeLast(3)
    }

    /** Gemma's pick, checked once more for a chat: no bare dates, no chit-chat, no notes. */
    private fun worthInAChat(d: Draft, l: ChatLine): Boolean {
        if (d.type == CardType.Note) return false
        if (l.poll != null) return openPoll(l.poll)
        // Gemma called it a poll but the line isn't one on screen: only a real "vote" ask counts
        if (d.type == CardType.Poll) return POLL_ASK.containsMatchIn(l.text) && !VOTED.containsMatchIn(l.text)
        if (chitChat(l.text) && d.amountPaise == null) return false
        if (d.type == CardType.Event && d.due == null && d.place == null) return false
        return true
    }

    /**
     * A change message ("viva moved to Seminar Hall") folds into the earlier thing it changes
     * (the viva): one card with the latest place and time, and what it replaced.
     */
    private fun foldChanges(list: List<Draft>): List<Draft> {
        val out = list.toMutableList()
        for (c in list.filter { it.type in setOf(CardType.Event, CardType.Task) && CHANGE.containsMatchIn(it.text) }) {
            val ci = out.indexOf(c).takeIf { it >= 0 } ?: continue
            val cw = Same.words(c.text) - CHANGE_WORDS
            val ei = out.indices.lastOrNull { i ->
                i != ci && out[i].sourceIndex < c.sourceIndex && out[i].type in setOf(CardType.Event, CardType.Task) &&
                    (Same.words(out[i].title + " " + out[i].text) intersect cw).any { it.length >= 3 && it.any(Char::isLetter) }
            } ?: continue
            val e = out[ei]
            val title = when {
                c.place != null && c.title.startsWith("Now at ") -> "${e.title.substringBefore(" at ")} at ${c.place}"
                c.place != null && c.title.contains(c.place) -> c.title
                else -> e.title
            }
            val merged = c.copy(
                type = e.type, direction = e.direction, title = title,
                due = c.due ?: e.due, place = c.place ?: e.place,
                counterparty = c.counterparty ?: e.counterparty, amountPaise = c.amountPaise ?: e.amountPaise,
                replaces = c.replaces ?: Same.changedFrom(e, c.copy(due = c.due ?: e.due, place = c.place ?: e.place)),
                mentions = e.mentions + c.mentions,
            )
            out[ci] = merged
            out.removeAt(ei)
        }
        return out
    }

    private val CHANGE_WORDS = setOf("changed", "change", "shifted", "moved", "postponed", "preponed", "rescheduled", "venue", "new", "time", "now", "instead")

    /** One line on why there was nothing to save, for the empty sheet. */
    fun nothingReason(t: Transcript): String {
        if (!isGroupRead(t)) return "No date, promise or detail worth keeping in this text."
        val real = t.lines.filterNot { ChatLayout.isUiStamp(it.text) }
        if (real.isEmpty()) return "Knot couldn't find any messages on this screen."
        val dated = real.count { DateEngine.findAll(it.text, it.base(t.now)).isNotEmpty() }
        return if (dated == 0) "Just chat here. No deadline, plan change or money owed."
        else "The dates here are only said in passing. Nobody promised anything by them."
    }

    /** The whole thing kept as a plain note, when the user wants it anyway. Null if it holds an OTP or Aadhaar. */
    fun asNote(t: Transcript, sourcePackage: String? = null): Draft? {
        val real = t.lines.filterNot { ChatLayout.isUiStamp(it.text) }.takeLast(40)
        val body = real.joinToString("\n") { l ->
            when (l.speaker) { null -> l.text; ChatLine.ME -> "You: ${l.text}"; else -> "${l.speaker}: ${l.text}" }
        }.trim()
        if (body.isEmpty()) return null
        val q = Understand.quick(body, com.codefathers.knot.understand.tier0.BaseTime(t.now, false), null, sourcePackage, t.appLabel)
        if (q.blockedReason != null) return null
        val title = t.chatTitle?.let { "Note from $it" }
            ?: Understand.defaultTitle(CardType.Note, Direction.None, null, null, emptyList(), body)
        return q.copy(
            type = CardType.Note, direction = Direction.None, title = title, due = null, amountPaise = null,
            counterparty = null, chatTitle = t.chatTitle, filledBy = "rules", sourceIndex = 0,
        )
    }
}
