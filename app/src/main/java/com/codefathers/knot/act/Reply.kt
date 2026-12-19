package com.codefathers.knot.act

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The language a reply should be written in: the one the other person wrote in. */
enum class ReplyLang(val label: String) {
    English("English"), Tamil("Tamil"), Tanglish("Tanglish"), Hindi("Hindi"), Hinglish("Hinglish"),
    /** Another language or script (Telugu, Bengali, Spanish...): start in English, Gemma rewrites it. */
    Other("their language");
}

/**
 * "Reply for me": short replies to the person behind a knot, written the way they wrote to you
 * (Tamil script, Tanglish, Hinglish...). Drafts only. The user edits and sends them from their
 * own app; Knot never sends anything.
 */
object Reply {
    enum class Kind { TheyOwe, IOwe, Plan, Ack }

    private val NO_REPLY = setOf(
        CardType.Wifi, CardType.Reference, CardType.Contact, CardType.Warranty, CardType.Document,
        CardType.List, CardType.Place, CardType.Bill, CardType.Renewal,
    )

    /** Someone to reply to: a person who wrote the message, or the other side of an open promise. */
    fun canReply(k: Knot): Boolean {
        if (k.status != Status.Open || k.type in NO_REPLY || k.sensitive) return false
        val sender = k.speaker?.takeIf { it.isNotBlank() && it != "me" }
        return sender != null || k.counterparty != null || k.chatTitle != null
    }

    fun kind(k: Knot): Kind = when {
        k.type in setOf(CardType.Event, CardType.Poll, CardType.Travel) -> Kind.Plan
        k.direction == Direction.OwedToYou -> Kind.TheyOwe
        k.direction == Direction.YouOwe -> Kind.IOwe
        else -> Kind.Ack
    }

    private val TAMIL_ROMAN = setOf(
        "naalaiku", "naalaikku", "nalaiku", "inniku", "innaiku", "enna", "venum", "sollu", "iruku", "irukku", "panniten", "pannu", "panren",
        "vaa", "vaanga", "varen", "varuven", "theriyum", "theriyala", "anupiten", "anuppu", "kudu", "kuduthuten", "tharen", "illa", "seri",
        "machan", "romba", "konjam", "eppo", "enga", "pannidu", "mudichiten", "poitu", "vandhu", "panna",
    )
    private val HINDI_ROMAN = setOf(
        "kal", "parso", "aaj", "abhi", "hai", "hain", "nahi", "nahin", "kya", "kyu", "kaise", "karo", "karna", "karunga", "dena", "dedo",
        "bhej", "bhejo", "baje", "yaar", "bhai", "accha", "haan", "mein", "tum", "aap", "kab", "kahan", "jaldi", "paise", "wapas", "dunga", "doonga",
    )

    /** From the script first, then from the common words of romanized chats. */
    fun language(text: String): ReplyLang {
        val counts = HashMap<Character.UnicodeScript, Int>()
        var letters = 0
        for (ch in text) if (ch.isLetter()) {
            letters++
            val s = Character.UnicodeScript.of(ch.code)
            if (s != Character.UnicodeScript.LATIN) counts[s] = (counts[s] ?: 0) + 1
        }
        val (script, n) = counts.maxByOrNull { it.value }?.toPair() ?: (null to 0)
        if (script != null && n >= 3 && n * 4 >= letters) return when (script) {
            Character.UnicodeScript.TAMIL -> ReplyLang.Tamil
            Character.UnicodeScript.DEVANAGARI -> ReplyLang.Hindi
            else -> ReplyLang.Other
        }
        val words = Regex("[a-z]+").findAll(text.lowercase()).map { it.value }.toList()
        val ta = words.count { it in TAMIL_ROMAN }
        val hi = words.count { it in HINDI_ROMAN }
        return when {
            ta >= 1 && ta >= hi -> ReplyLang.Tanglish
            hi >= 2 || (hi == 1 && words.size <= 6) -> ReplyLang.Hinglish
            else -> ReplyLang.English
        }
    }

    /** The other person's words when we know which lines are theirs; else the whole message. */
    fun languageOf(k: Knot): ReplyLang = language(k.sourceText.substringBefore("\n\nEarlier: "))

    fun drafts(k: Knot, lang: ReplyLang = languageOf(k), today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<String> {
        val who = (k.speaker?.takeIf { it != "me" } ?: k.counterparty)?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
        val due = k.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }?.takeIf { !it.isBefore(today) }
        val day = due?.let { Day(it, today) }
        val money = k.amountPaise?.let { Extractors.formatRupees(it) }
        val l = if (lang == ReplyLang.Other) ReplyLang.English else lang
        return when (kind(k)) {
            Kind.TheyOwe -> theyOwe(l, who, day, money, k.type)
            Kind.IOwe -> iOwe(l, who, day, money)
            Kind.Plan -> plan(l, who, day)
            Kind.Ack -> ack(l, who)
        }.map { d ->
            d.replace(Regex(" {2,}"), " ").replace(" ,", ",").trim()
                .replace(Regex("([.!?] )(\\p{Ll})")) { m -> m.groupValues[1] + m.groupValues[2].uppercase() }
        }
    }

    /** A due day said the way each language says it. */
    private class Day(val date: LocalDate, today: LocalDate) {
        val offset = java.time.temporal.ChronoUnit.DAYS.between(today, date)
        fun en() = when (offset) { 0L -> "today"; 1L -> "tomorrow"; else -> fmtDay(date) }
        fun enBy() = when (offset) { 0L, 1L -> en(); else -> "by ${en()}" }
        fun ta() = when (offset) { 0L -> "இன்று"; 1L -> "நாளை"; else -> DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ta")).format(date) }
        fun taBy() = when (offset) { 0L -> "இன்றைக்குள்"; 1L -> "நாளைக்குள்"; else -> "${ta()} அன்றைக்குள்" }
        fun tg() = when (offset) { 0L -> "innaiku"; 1L -> "naalaiku"; else -> fmtDay(date) }
        fun tgBy() = when (offset) { 0L -> "innaikulla"; 1L -> "naalaikulla"; else -> "${fmtDay(date)} kulla" }
        fun hi() = when (offset) { 0L -> "आज"; 1L -> "कल"; else -> DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("hi")).format(date) }
        fun hg() = when (offset) { 0L -> "aaj"; 1L -> "kal"; else -> fmtDay(date) }
    }

    private fun hiName(who: String?) = who?.let { " $it" } ?: ""

    private fun theyOwe(l: ReplyLang, who: String?, d: Day?, money: String?, type: CardType): List<String> {
        val w = hiName(who)
        val company = type in setOf(CardType.Refund, CardType.Delivery, CardType.Callback)
        return when (l) {
            ReplyLang.Tamil -> listOfNotNull(
                "சரி$w, நன்றி." + (d?.let { " ${it.ta()} வரை காத்திருக்கிறேன்." } ?: ""),
                d?.let { "சரி, ${it.taBy()} ${if (money != null) "$money அனுப்பிடுங்க" else "முடிச்சிடுங்க"}. நன்றி!" },
                if (!company) "அவசரம் இல்லை$w, உங்களுக்கு முடியும்போது கொடுங்க." else null,
            )
            ReplyLang.Tanglish -> listOfNotNull(
                "Seri$w, thanks." + (d?.let { " ${it.tg()} varaikum wait panren." } ?: ""),
                d?.let { "Ok, ${it.tgBy()} ${if (money != null) "$money anupidunga" else "mudichidunga"}. Thanks!" },
                if (!company) "No rush$w, mudinja appo kudunga." else null,
            )
            ReplyLang.Hindi -> listOfNotNull(
                "ठीक है$w, धन्यवाद।" + (d?.let { " ${it.hi()} तक भेज देना।" } ?: ""),
                d?.let { "ठीक है, ${it.hi()} तक ${if (money != null) "$money" else "यह"} मिल जाएगा ना?" },
                if (!company) "कोई जल्दी नहीं$w, जब हो सके तब दे देना।" else null,
            )
            ReplyLang.Hinglish -> listOfNotNull(
                "Theek hai$w, thanks." + (d?.let { " ${it.hg()} tak bhej dena." } ?: ""),
                d?.let { "Ok, ${it.hg()} tak ${if (money != null) "$money" else "ho"} jayega na?" },
                if (!company) "Koi jaldi nahi$w, jab ho sake tab de dena." else null,
            )
            else -> listOfNotNull(
                "Okay$w, thanks." + (d?.let { " I'll wait till ${it.en()}." } ?: ""),
                d?.let { "Sure, please ${if (money != null) "send the $money" else "get it done"} ${it.enBy()}. Thanks!" },
                if (!company) "No rush$w, whenever you can." else null,
            )
        }
    }

    private fun iOwe(l: ReplyLang, who: String?, d: Day?, money: String?): List<String> {
        val w = hiName(who)
        return when (l) {
            ReplyLang.Tamil -> listOfNotNull(
                if (money != null) "சரி$w, $money ${d?.taBy() ?: "சீக்கிரம்"} தந்துடுறேன்." else "சரி$w, ${d?.taBy() ?: "சீக்கிரம்"} முடிச்சிடுறேன்.",
                "கவனத்தில் வைத்திருக்கிறேன். முடிந்ததும் சொல்கிறேன்.",
                "கொஞ்சம் தாமதம் ஆகலாம்$w. எப்போ வரை பரவாயில்லை?",
            )
            ReplyLang.Tanglish -> listOfNotNull(
                if (money != null) "Seri$w, $money ${d?.tgBy() ?: "seekiram"} tharen." else "Seri$w, ${d?.tgBy() ?: "seekiram"} mudichidren.",
                "Nyabagam iruku. Mudichitu solren.",
                "Konjam late aagum$w. Eppo varaikum ok?",
            )
            ReplyLang.Hindi -> listOfNotNull(
                if (money != null) "ठीक है$w, $money ${d?.let { "${it.hi()} तक" } ?: "जल्दी"} मिल जाएँगे।" else "ठीक है$w, ${d?.let { "${it.hi()} तक" } ?: "जल्दी"} हो जाएगा।",
                "याद है, हो जाने पर बता देंगे।",
                "थोड़ी देर हो सकती है$w। कब तक चलेगा?",
            )
            ReplyLang.Hinglish -> listOfNotNull(
                if (money != null) "Theek hai$w, $money ${d?.let { "${it.hg()} tak" } ?: "jaldi"} mil jayenge." else "Theek hai$w, ${d?.let { "${it.hg()} tak" } ?: "jaldi"} ho jayega.",
                "Yaad hai, ho jaye toh bata denge.",
                "Thoda late ho sakta hai$w. Kab tak chalega?",
            )
            else -> listOfNotNull(
                if (money != null) "Sure$w, I'll pay you back $money ${d?.enBy() ?: "soon"}." else "Sure$w, I'll get it done ${d?.enBy() ?: "soon"}.",
                "Noted. I'll tell you once it's done.",
                "It might take a little longer$w. Is a day or two later okay?",
            )
        }
    }

    private fun plan(l: ReplyLang, who: String?, d: Day?): List<String> {
        val w = hiName(who)
        return when (l) {
            ReplyLang.Tamil -> listOf("நான் வருவேன்!" + (d?.let { " ${it.ta()} பார்க்கலாம்." } ?: ""), "மன்னிக்கவும்$w, இந்த முறை வர முடியாது.", "நேரம் மற்றும் இடம் மறுபடி அனுப்புங்க?")
            ReplyLang.Tanglish -> listOf("Naan varen!" + (d?.let { " ${it.tg()} paakalam." } ?: ""), "Sorry$w, indha thadava vara mudiyadhu.", "Time and place oru thadava anupunga?")
            ReplyLang.Hindi -> listOf("हाँ, मिलते हैं" + (d?.let { " ${it.hi()}" } ?: "") + "!", "माफ़ करना$w, इस बार नहीं हो पाएगा।", "समय और जगह एक बार फिर भेज दो?")
            ReplyLang.Hinglish -> listOf("Haan, milte hain" + (d?.let { " ${it.hg()}" } ?: "") + "!", "Sorry$w, is baar nahi ho payega.", "Time aur jagah ek baar phir bhej do?")
            else -> listOf("Count me in!" + (d?.let { " See you ${it.en()}." } ?: ""), "Sorry$w, I can't make it this time.", "Could you send the time and place again?")
        }
    }

    private fun ack(l: ReplyLang, who: String?): List<String> {
        val w = hiName(who)
        return when (l) {
            ReplyLang.Tamil -> listOf("சரி$w, நன்றி!", "புரிந்தது, பார்த்துக்கொள்கிறேன்.")
            ReplyLang.Tanglish -> listOf("Seri$w, thanks!", "Purinjidhu, paathukaren.")
            ReplyLang.Hindi -> listOf("ठीक है$w, धन्यवाद!", "समझ गए, देख लेंगे।")
            ReplyLang.Hinglish -> listOf("Theek hai$w, thanks!", "Samajh gaye, dekh lenge.")
            else -> listOf("Got it$w, thanks!", "Noted, I'll take care of it.")
        }
    }

    /** For Gemma, when the other person wrote in a language we have no ready replies for. */
    const val REWRITE_SYSTEM = "Rewrite the reply in the same language, script and tone as the earlier message from this person. " +
        "Keep every name, number, date and amount exactly. Keep it short and friendly. Output only the rewritten reply."
}
