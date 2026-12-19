package com.codefathers.knot.ui.elder

import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.understand.tier0.Extractors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The languages a card can be read aloud in. */
enum class SpeakLang(val tag: String, val label: String) {
    Tamil("ta-IN", "தமிழ்"),
    Hindi("hi-IN", "हिंदी"),
    English("en-IN", "English");

    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        fun of(tag: String?): SpeakLang? = entries.firstOrNull { it.tag == tag }

        private val TAMIL_WORDS = setOf(
            "naalaiku", "naalaikku", "nalaiku", "inniku", "innaiku", "enna", "venum", "sollu", "iruku", "irukku", "panniten", "pannu",
            "varen", "varuven", "theriyum", "anupiten", "anuppu", "kudu", "kuduthuten", "illa", "seri", "machan", "romba", "konjam", "eppo", "enga", "vaanga",
        )
        private val HINDI_WORDS = setOf(
            "kal", "parso", "aaj", "abhi", "hai", "hain", "nahi", "nahin", "kya", "karo", "karna", "karunga", "dena", "dedo", "bhej", "bhejo",
            "baje", "yaar", "bhai", "accha", "haan", "mein", "tum", "aap", "kab", "kahan", "jaldi", "paise", "wapas",
        )

        /** The language the message was written in, read from its script or its common words. */
        fun guess(text: String): SpeakLang {
            var tamil = 0; var deva = 0
            for (ch in text) when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.TAMIL -> tamil++
                Character.UnicodeScript.DEVANAGARI -> deva++
                else -> {}
            }
            if (tamil >= 3 && tamil >= deva) return Tamil
            if (deva >= 3) return Hindi
            val words = Regex("[a-z]+").findAll(text.lowercase()).map { it.value }.toList()
            val ta = words.count { it in TAMIL_WORDS }
            val hi = words.count { it in HINDI_WORDS }
            return when {
                ta >= 1 && ta >= hi -> Tamil
                hi >= 2 || (hi == 1 && words.size <= 6) -> Hindi
                else -> English
            }
        }
    }
}

/**
 * A card said as a short spoken sentence, for elder mode: what it is, who owes whom how much,
 * and when, in plain words a voice can read. Names and the title stay as written.
 */
object Spoken {

    fun of(k: Knot, lang: SpeakLang, now: LocalDateTime = LocalDateTime.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val amount = k.amountPaise?.let { Extractors.formatRupees(it).removePrefix("₹") }
        val who = k.counterparty?.trim()?.takeIf { it.isNotEmpty() && !k.sensitive }
        val due = k.dueAt?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
        val parts = mutableListOf(k.title.trim().trimEnd('.', '!', '।') + stop(lang))
        side(k.direction, who, amount, lang)?.let { parts += it }
        if (due != null) parts += dueSentence(due, k.dueHasTime, now, lang)
        k.place?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += placeSentence(it, lang) }
        return parts.joinToString(" ")
    }

    private fun stop(lang: SpeakLang) = if (lang == SpeakLang.Hindi) "।" else "."

    private fun side(dir: Direction, who: String?, amount: String?, lang: SpeakLang): String? = when (lang) {
        SpeakLang.English -> when (dir) {
            Direction.OwedToYou -> when {
                who != null && amount != null -> "$who owes you $amount rupees."
                amount != null -> "$amount rupees should come back to you."
                who != null -> "$who owes you this."
                else -> "This is owed to you."
            }
            Direction.YouOwe -> when {
                who != null && amount != null -> "You owe $who $amount rupees."
                amount != null -> "You have to pay $amount rupees."
                who != null -> "You promised this to $who."
                else -> "This is yours to do."
            }
            Direction.None -> amount?.let { "Amount: $it rupees." }
        }
        SpeakLang.Tamil -> when (dir) {
            Direction.OwedToYou -> when {
                who != null && amount != null -> "$who உங்களுக்கு $amount ரூபாய் தர வேண்டும்."
                amount != null -> "உங்களுக்கு $amount ரூபாய் திரும்ப வர வேண்டும்."
                who != null -> "இது $who உங்களுக்குத் தர வேண்டியது."
                else -> "இது உங்களுக்கு வர வேண்டியது."
            }
            Direction.YouOwe -> when {
                who != null && amount != null -> "நீங்கள் $who அவர்களுக்கு $amount ரூபாய் தர வேண்டும்."
                amount != null -> "நீங்கள் $amount ரூபாய் கட்ட வேண்டும்."
                who != null -> "இதை $who அவர்களுக்குச் செய்வதாகச் சொன்னீர்கள்."
                else -> "இது நீங்கள் செய்ய வேண்டியது."
            }
            Direction.None -> amount?.let { "தொகை: $it ரூபாய்." }
        }
        SpeakLang.Hindi -> when (dir) {
            Direction.OwedToYou -> when {
                who != null && amount != null -> "$who को आपको $amount रुपये देने हैं।"
                amount != null -> "आपको $amount रुपये वापस मिलने हैं।"
                who != null -> "यह $who से आपको मिलना है।"
                else -> "यह आपको मिलना है।"
            }
            Direction.YouOwe -> when {
                who != null && amount != null -> "आपको $who को $amount रुपये देने हैं।"
                amount != null -> "आपको $amount रुपये भरने हैं।"
                who != null -> "आपने $who से यह करने का वादा किया है।"
                else -> "यह आपको करना है।"
            }
            Direction.None -> amount?.let { "रकम: $it रुपये।" }
        }
    }

    private fun dueSentence(due: LocalDateTime, hasTime: Boolean, now: LocalDateTime, lang: SpeakLang): String {
        val days = ChronoUnit.DAYS.between(now.toLocalDate(), due.toLocalDate())
        val late = if (hasTime) due.isBefore(now) else days < 0
        val time = if (hasTime) " " + timeWords(due.toLocalTime(), lang) else ""
        if (late) {
            val n = -days
            return when (lang) {
                SpeakLang.English -> if (n >= 1) "It is $n day${if (n == 1L) "" else "s"} late. It was due on ${day(due.toLocalDate(), lang)}." else "It was due today$time. It is late."
                SpeakLang.Tamil -> if (n >= 1) "$n நாள் தாமதம் ஆகிவிட்டது. கடைசி நாள் ${day(due.toLocalDate(), lang)}." else "இன்று$time முடிந்திருக்க வேண்டும். தாமதம் ஆகிவிட்டது."
                SpeakLang.Hindi -> if (n >= 1) "$n दिन की देरी हो गई है। आखिरी तारीख ${day(due.toLocalDate(), lang)} थी।" else "यह आज$time होना था। देरी हो गई है।"
            }
        }
        val whenText = when (days) {
            0L -> when (lang) { SpeakLang.English -> "today"; SpeakLang.Tamil -> "இன்று"; SpeakLang.Hindi -> "आज" }
            1L -> when (lang) { SpeakLang.English -> "tomorrow"; SpeakLang.Tamil -> "நாளை"; SpeakLang.Hindi -> "कल" }
            else -> day(due.toLocalDate(), lang)
        }
        return when (lang) {
            SpeakLang.English -> "Due ${if (days <= 1) "" else "on "}$whenText$time."
            SpeakLang.Tamil -> "கடைசி நாள்: $whenText$time."
            SpeakLang.Hindi -> "आखिरी तारीख: $whenText$time।"
        }
    }

    private fun placeSentence(place: String, lang: SpeakLang) = when (lang) {
        SpeakLang.English -> "Place: $place."
        SpeakLang.Tamil -> "இடம்: $place."
        SpeakLang.Hindi -> "जगह: $place।"
    }

    /** "Tuesday, 29 December" in the language itself. */
    fun day(d: LocalDate, lang: SpeakLang): String = DateTimeFormatter.ofPattern("EEEE, d MMMM", lang.locale).format(d)

    /** "at 6 PM", "மாலை 6 மணிக்கு", "शाम 6 बजे": the part of the day is said the way people say it. */
    fun timeWords(t: LocalTime, lang: SpeakLang): String {
        val h12 = (t.hour % 12).let { if (it == 0) 12 else it }
        val clock = if (t.minute == 0) "$h12" else "$h12:%02d".format(t.minute)
        return when (lang) {
            SpeakLang.English -> "at $clock ${if (t.hour < 12) "AM" else "PM"}"
            SpeakLang.Tamil -> {
                val part = when (t.hour) { in 5..11 -> "காலை"; in 12..15 -> "மதியம்"; in 16..19 -> "மாலை"; else -> "இரவு" }
                "$part $clock மணிக்கு"
            }
            SpeakLang.Hindi -> {
                val part = when (t.hour) { in 5..11 -> "सुबह"; in 12..15 -> "दोपहर"; in 16..19 -> "शाम"; else -> "रात" }
                "$part $clock बजे"
            }
        }
    }
}
