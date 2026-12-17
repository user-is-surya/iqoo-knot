package com.codefathers.knot.understand.tier0

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

/** When the text was written. Dates like "in 3 days" count from here. */
data class BaseTime(val at: LocalDateTime, val fromMessage: Boolean) {
    val label: String get() = if (fromMessage) "Message sent ${fmtDay(at.toLocalDate())}" else "Saved ${fmtDay(at.toLocalDate())}"
}

/** A date (and maybe a time) found in the text, with how it was worked out. */
data class DueMention(
    val start: Int,
    val end: Int,
    val phrase: String,
    val date: LocalDate,
    val time: LocalTime?,
    val kind: Kind,
    val explanation: String,
) {
    enum class Kind { Offset, RelativeDay, Weekday, Absolute, TimeOnly }

    /** A due date without a time counts as the end of that day. */
    val dueAt: LocalDateTime get() = date.atTime(time ?: LocalTime.of(23, 59))
}

/**
 * Finds due dates in Indian-style messages, in English, Tamil, Hindi and the mixes
 * people actually type ("naalaiku 10am ku", "kal 5 baje", "5-7 working days").
 */
object DateEngine {

    fun findAll(text: String, base: BaseTime): List<DueMention> {
        val t = normalize(text)
        val taken = BooleanArray(t.length)
        val dates = ArrayList<DueMention>()

        fun free(r: IntRange) = r.none { taken[it] }
        fun take(r: IntRange) = r.forEach { taken[it] = true }

        // order matters: the most specific patterns claim their text first
        for (m in ABSOLUTE_DMY.findAll(t)) if (free(m.range)) absoluteDmy(m, base)?.let { dates += it; take(m.range) }
        for (m in ABSOLUTE_MDY.findAll(t)) if (free(m.range)) absoluteMdy(m, base)?.let { dates += it; take(m.range) }
        for (m in NUMERIC_DATE.findAll(t)) if (free(m.range)) numeric(m, base)?.let { dates += it; take(m.range) }
        for (m in OFFSET.findAll(t)) if (free(m.range)) offset(m, t, base)?.let { dates += it; take(m.range) }
        for (m in RELATIVE_DAY.findAll(t)) if (free(m.range)) relativeDay(m, base)?.let { dates += it; take(m.range) }
        for (m in WEEKDAY.findAll(t)) if (free(m.range)) weekday(m, base)?.let { dates += it; take(m.range) }

        val times = TIME.findAll(t).filter { free(it.range) }.mapNotNull { timeOf(it, t) }.toList()
        val usedTimes = HashSet<Int>()

        // attach a nearby time to each date ("naalaiku 10am", "Monday 9 AM")
        val withTimes = dates.map { d ->
            if (d.time != null) return@map d
            val near = times.withIndex()
                .filter { (i, tm) -> i !in usedTimes && gap(d.start, d.end, tm.start, tm.end) <= 24 }
                .minByOrNull { (_, tm) -> gap(d.start, d.end, tm.start, tm.end) }
                ?: return@map d
            usedTimes += near.index
            val tm = near.value
            d.copy(
                start = minOf(d.start, tm.start),
                end = maxOf(d.end, tm.end),
                phrase = text.substring(minOf(d.start, tm.start), maxOf(d.end, tm.end)).trim(),
                time = tm.time,
                explanation = "${d.explanation}, ${fmtTime(tm.time)}",
            )
        }

        // a time on its own ("by 9 PM") means today, or tomorrow if that time has passed
        val timeOnly = times.withIndex().filter { it.index !in usedTimes }.map { (_, tm) ->
            val today = base.at.toLocalDate()
            val day = if (tm.time.isAfter(base.at.toLocalTime())) today else today.plusDays(1)
            DueMention(
                tm.start, tm.end, text.substring(tm.start, tm.end).trim(), day, tm.time, DueMention.Kind.TimeOnly,
                "${base.label}, next ${fmtTime(tm.time)} = ${fmtDay(day)}, ${fmtTime(tm.time)}",
            )
        }

        return (withTimes + timeOnly).sortedBy { it.start }
    }

    /** The due date of a promise: the first date that isn't before the base day. */
    fun due(text: String, base: BaseTime): DueMention? {
        val all = findAll(text, base)
        return all.firstOrNull { !it.date.isBefore(base.at.toLocalDate()) } ?: all.firstOrNull()
    }

    // ---------- working days ----------

    fun addWorkingDays(start: LocalDate, days: Int): LocalDate {
        var d = start
        var left = days
        while (left > 0) {
            d = d.plusDays(1)
            if (d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY) left--
        }
        return d
    }

    // ---------- pattern handlers ----------

    private fun offset(m: MatchResult, t: String, base: BaseTime): DueMention? {
        val after = t.substring(m.range.last + 1).trimStart()
        if (after.startsWith("ago") || after.startsWith("back") || after.startsWith("munnadi") || after.startsWith("pehle")) return null

        val lo = numberOf(m.groupValues[1]) ?: return null
        val hi = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { numberOf(it) ?: return null }
        val n = maxOf(lo, hi ?: lo) // the later end of a range
        if (n <= 0 || n > 400) return null
        val working = m.groupValues[3].isNotEmpty()
        val unit = m.groupValues[4]
        val rangeNote = if (hi != null) " (the later end of $lo-$hi)" else ""
        val b = base.at

        return when {
            unit.startsWith("h") || unit.startsWith("ghant") -> {
                val at = b.plusHours(n.toLong())
                DueMention(m.range.first, m.range.last + 1, m.value.trim(), at.toLocalDate(), at.toLocalTime(), DueMention.Kind.Offset,
                    "${base.label} + $n hours$rangeNote = ${fmtDay(at.toLocalDate())}, ${fmtTime(at.toLocalTime())}")
            }
            unit.startsWith("week") || unit.startsWith("hafte") || unit.startsWith("vaaram") -> {
                val d = if (working) addWorkingDays(b.toLocalDate(), n * 5) else b.toLocalDate().plusWeeks(n.toLong())
                DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Offset,
                    "${base.label} + $n ${if (working) "working " else ""}week${if (n > 1) "s" else ""}$rangeNote = ${fmtDay(d)}")
            }
            else -> {
                val d = if (working) addWorkingDays(b.toLocalDate(), n) else b.toLocalDate().plusDays(n.toLong())
                val what = if (working) "working day" else "day"
                DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Offset,
                    "${base.label} + $n $what${if (n > 1) "s" else ""}$rangeNote = ${fmtDay(d)}")
            }
        }
    }

    private fun relativeDay(m: MatchResult, base: BaseTime): DueMention {
        val word = m.value.trim()
        val w = word.lowercase(Locale.ROOT)
        val days = when {
            TODAY_WORDS.any { w.startsWith(it) } -> 0
            DAY_AFTER_WORDS.any { w.startsWith(it) } -> 2
            else -> 1
        }
        val tonight = w.startsWith("tonight") || w.startsWith("aaj raat")
        val d = base.at.toLocalDate().plusDays(days.toLong())
        val time = if (tonight) LocalTime.of(21, 0) else null
        val what = when (days) { 0 -> "same day"; 1 -> "+ 1 day"; else -> "+ 2 days" }
        val tail = if (time != null) ", ${fmtTime(time)}" else ""
        return DueMention(m.range.first, m.range.last + 1, word, d, time, DueMention.Kind.RelativeDay,
            "${base.label} $what (\"$word\") = ${fmtDay(d)}$tail")
    }

    private fun weekday(m: MatchResult, base: BaseTime): DueMention? {
        val qualifier = m.groupValues[1]
        val name = m.groupValues[2]
        val dow = WEEKDAYS.entries.firstOrNull { (k, _) -> name.startsWith(k) }?.value ?: return null
        val short = name.length <= 4 && name !in setOf("velli", "sani")
        if (short && qualifier.isEmpty() && m.groupValues[0].trim().split(Regex("\\s+")).size == 1) {
            // "sat", "sun", "wed" alone are too often ordinary words; need "by/on/next sat"
            if (!PRE_WEEKDAY.containsMatchIn(m.groupValues[0])) return null
        }
        val today = base.at.toLocalDate()
        val d = today.with(TemporalAdjusters.next(dow))
        val label = when (qualifier) { "next" -> "Next"; "this" -> "This"; "coming" -> "Coming"; else -> "The next" }
        return DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Weekday,
            "$label ${dow.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} after ${fmtDay(today)} = ${fmtDay(d)}")
    }

    private fun absoluteDmy(m: MatchResult, base: BaseTime): DueMention? {
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = monthOf(m.groupValues[2]) ?: return null
        val year = yearOf(m.groupValues[3], m.groupValues[4])
        return absolute(m, day, month, year, base)
    }

    private fun absoluteMdy(m: MatchResult, base: BaseTime): DueMention? {
        val month = monthOf(m.groupValues[1]) ?: return null
        val day = m.groupValues[2].toIntOrNull() ?: return null
        val year = m.groupValues[3].toIntOrNull()
        return absolute(m, day, month, year, base)
    }

    private fun numeric(m: MatchResult, base: BaseTime): DueMention? {
        val day = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        var year = m.groupValues[3].toInt()
        if (year < 100) year += 2000
        return absolute(m, day, month, year, base)
    }

    private fun absolute(m: MatchResult, day: Int, month: Int, year: Int?, base: BaseTime): DueMention? {
        if (month !in 1..12 || day !in 1..31) return null
        val d = try {
            if (year != null) LocalDate.of(year, month, day) else closestYear(day, month, base.at.toLocalDate())
        } catch (_: Exception) { return null }
        val why = if (year != null) "Written in the message" else "Written in the message (year taken as ${d.year})"
        return DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Absolute, "$why = ${fmtDay(d)}")
    }

    private fun closestYear(day: Int, month: Int, ref: LocalDate): LocalDate =
        listOf(ref.year - 1, ref.year, ref.year + 1)
            .mapNotNull { y -> runCatching { LocalDate.of(y, month, day) }.getOrNull() }
            .minBy { abs(ChronoUnit.DAYS.between(ref, it)) }

    private data class TimeHit(val start: Int, val end: Int, val time: LocalTime)

    private fun timeOf(m: MatchResult, t: String): TimeHit? {
        val g = m.groups
        val hour: Int
        var minute = 0
        var marker: String? = null
        when {
            g["h1"] != null -> {
                hour = g["h1"]!!.value.toInt(); minute = g["m1"]?.value?.toInt() ?: 0; marker = g["ap"]!!.value
            }
            g["h2"] != null -> { hour = g["h2"]!!.value.toInt(); minute = g["m2"]!!.value.toInt() }
            g["h3"] != null -> hour = g["h3"]!!.value.toInt()
            g["word"] != null -> {
                val word = g["word"]!!.value
                val time = when {
                    word.startsWith("noon") -> LocalTime.NOON
                    word.startsWith("midnight") -> LocalTime.of(23, 59)
                    else -> LocalTime.of(18, 0) // eod / end of day
                }
                return TimeHit(m.range.first, m.range.last + 1, time)
            }
            else -> return null
        }
        if (hour > 23 || minute > 59) return null
        val h = when {
            marker != null && marker.startsWith("p") && hour < 12 -> hour + 12
            marker != null && marker.startsWith("a") && hour == 12 -> 0
            marker != null -> hour
            hour >= 13 -> hour
            else -> guessHalf(hour, t)
        }
        return TimeHit(m.range.first, m.range.last + 1, LocalTime.of(h, minute))
    }

    /** No am/pm written: use words like "morning"/"shaam" if present, else what people usually mean. */
    private fun guessHalf(hour: Int, t: String): Int = when {
        MORNING.containsMatchIn(t) -> if (hour == 12) 0 else hour
        EVENING.containsMatchIn(t) -> if (hour < 12) hour + 12 else hour
        hour in 1..7 -> hour + 12
        else -> hour
    }

    // ---------- helpers ----------

    private fun gap(s1: Int, e1: Int, s2: Int, e2: Int) = when {
        e1 <= s2 -> s2 - e1
        e2 <= s1 -> s1 - e2
        else -> 0
    }

    /** Lowercase and unify dashes, keeping every character at the same index. */
    private fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            sb.append(
                when (c) {
                    '–', '—', '−' -> '-'
                    else -> c.lowercaseChar()
                },
            )
        }
        return sb.toString()
    }

    private fun numberOf(s: String): Int? = s.toIntOrNull() ?: NUMBER_WORDS[s]

    private fun monthOf(s: String): Int? = MONTHS.entries.firstOrNull { (k, _) -> s.startsWith(k) }?.value

    private fun yearOf(four: String, two: String): Int? =
        four.toIntOrNull() ?: two.toIntOrNull()?.let { 2000 + it }

    // ---------- vocab ----------

    private val NUMBER_WORDS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "a" to 1,
    )

    private val MONTHS = linkedMapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private val WEEKDAYS = linkedMapOf(
        "mon" to DayOfWeek.MONDAY, "somvar" to DayOfWeek.MONDAY, "thingal" to DayOfWeek.MONDAY,
        "tue" to DayOfWeek.TUESDAY, "mangalvar" to DayOfWeek.TUESDAY, "sevvai" to DayOfWeek.TUESDAY,
        "wed" to DayOfWeek.WEDNESDAY, "budhvar" to DayOfWeek.WEDNESDAY, "budhan" to DayOfWeek.WEDNESDAY,
        "thu" to DayOfWeek.THURSDAY, "guruvar" to DayOfWeek.THURSDAY, "viyazhan" to DayOfWeek.THURSDAY, "vyazhan" to DayOfWeek.THURSDAY,
        "fri" to DayOfWeek.FRIDAY, "shukravar" to DayOfWeek.FRIDAY, "velli" to DayOfWeek.FRIDAY,
        "sat" to DayOfWeek.SATURDAY, "shanivar" to DayOfWeek.SATURDAY, "sani" to DayOfWeek.SATURDAY,
        "sun" to DayOfWeek.SUNDAY, "ravivar" to DayOfWeek.SUNDAY, "nyayiru" to DayOfWeek.SUNDAY, "gnayiru" to DayOfWeek.SUNDAY,
    )

    private val TODAY_WORDS = listOf("today", "tonight", "indru", "inniku", "innaiku", "aaj", "இன்று", "இன்னைக்கு", "आज")
    private val DAY_AFTER_WORDS = listOf("day after tomorrow", "parso", "parson", "naalanniku", "naalanikku", "nalanniku", "நாளை மறுநாள்", "परसों")

    // boundaries that also work for Tamil and Devanagari (Java's \b is ASCII-only)
    private const val B = "(?<![\\p{L}\\p{M}\\p{N}])"
    private const val E = "(?![\\p{L}\\p{N}])"
    private const val MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"

    private val ABSOLUTE_DMY = Regex("$B(\\d{1,2})(?:st|nd|rd|th)?(?:\\s+of)?[\\s-]*$MONTH\\.?(?:[\\s,-]+(\\d{4})|\\s*'(\\d{2}))?$E")
    private val ABSOLUTE_MDY = Regex("$B$MONTH\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?$E")
    private val NUMERIC_DATE = Regex("$B(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}|\\d{2})$E")

    private val OFFSET = Regex(
        "$B(?:(?:in|within|after|upto|up to|takes?)\\s+)?" +
            "(\\d{1,3}|one|two|three|four|five|six|seven|eight|nine|ten|a)" +
            "(?:\\s*(?:-|to)\\s*(\\d{1,3}))?\\s*" +
            "(working\\s+|business\\s+|bank\\s+)?" +
            "(days?|din|naal(?:il|ukkul)?|weeks?|hafte|vaaram|hours?|hrs?|ghante?)$E",
    )

    private val RELATIVE_DAY = Regex(
        "$B(day after tomorrow|tonight|today|tomorrow|tmrw|tmrow|tmr|2mrw|tomo|naalaiku|naalaikku|naalaikki|naalai|nalaiku|nalaikku|" +
            "naalanniku|naalanikku|nalanniku|indru|inniku|innaiku|aaj raat|aaj|kal|parso|parson)$E" +
            "|நாளை மறுநாள்|நாளைக்கு|நாளை|இன்னைக்கு|இன்று|परसों|कल|आज",
    )

    private val WEEKDAY = Regex(
        "$B(?:(?:by|on|till|until|before)\\s+)?" +
            "(?:(next|this|coming)\\s+)?" +
            "(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun|" +
            "somvar|mangalvar|budhvar|guruvar|shukravar|shanivar|ravivar|thingal|sevvai|budhan|viyazhan|vyazhan|velli|sani|nyayiru|gnayiru)" +
            "(?:kizhamai|kilamai)?$E",
    )
    private val PRE_WEEKDAY = Regex("^(by|on|till|until|before|this|next|coming)\\s")

    private val TIME = Regex(
        "$B(?:(?<h1>\\d{1,2})(?:[:.](?<m1>\\d{2}))?\\s*(?<ap>am|pm|a\\.m\\.?|p\\.m\\.?)(?![\\p{L}])" +
            "|(?<h2>\\d{1,2}):(?<m2>\\d{2})(?!\\d)" +
            "|(?<h3>\\d{1,2})\\s*(?:baje|bje|mani(?:ku|kku|kki)?|o'?clock)$E" +
            "|(?<word>noon|midnight|eod|end of day))",
    )

    private val MORNING = Regex("morning|subah|kaalai|kalai|காலை|सुबह")
    private val EVENING = Regex("evening|night|shaam|sham|raat|saayangalam|iravu|tonight|மாலை|இரவு|शाम|रात")
}

private val DAY_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

fun fmtDay(d: LocalDate): String = DAY_FMT.format(d)
fun fmtTime(t: LocalTime): String = TIME_FMT.format(t).replace(":00 ", " ")
