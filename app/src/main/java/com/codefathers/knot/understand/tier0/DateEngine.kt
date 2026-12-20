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
    /** The end of a window like "8 AM - 3 PM", when one was written. */
    val endTime: LocalTime? = null,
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
        for (m in OTHER_DATE.findAll(t)) if (free(m.range)) otherDate(m, base)?.let { dates += it; take(m.range) }
        for (m in DAY_OF_MONTH.findAll(t)) if (free(m.range)) dayOfMonth(m, base)?.let { dates += it; take(m.range) }
        for (m in OFFSET.findAll(t)) if (free(m.range)) offset(m, t, base)?.let { dates += it; take(m.range) }
        for (m in OTHER_OFFSET.findAll(t)) if (free(m.range)) offset(m, t, base)?.let { dates += it; take(m.range) }
        for (m in RELATIVE_DAY.findAll(t)) if (free(m.range)) relativeDay(m, base)?.let { dates += it; take(m.range) }
        for (m in WEEKDAY.findAll(t)) if (free(m.range)) weekday(m, base)?.let { dates += it; take(m.range) }
        for (m in OTHER_WEEKDAY.findAll(t)) if (free(m.range)) otherWeekday(m, base)?.let { dates += it; take(m.range) }
        for (m in TA_WEEKDAY.findAll(t)) if (free(m.range)) tamilWeekday(m, base)?.let { dates += it; take(m.range) }

        // "Saturday, 19-12-2026" or "19 Dec (Sat)": the written date wins, the weekday is part of it
        val absolutes = dates.filter { it.kind == DueMention.Kind.Absolute }
        val merged = dates.mapNotNull { d ->
            when (d.kind) {
                DueMention.Kind.Weekday ->
                    if (absolutes.any { a -> gap(a.start, a.end, d.start, d.end) <= 4 && onlySeparators(t, a, d) }) null else d
                DueMention.Kind.Absolute -> {
                    val wd = dates.firstOrNull { w -> w.kind == DueMention.Kind.Weekday && gap(d.start, d.end, w.start, w.end) <= 4 && onlySeparators(t, d, w) }
                    if (wd == null) d else {
                        val s = minOf(d.start, wd.start); val e = maxOf(d.end, wd.end)
                        d.copy(start = s, end = e, phrase = text.substring(s, e).trim())
                    }
                }
                else -> d
            }
        }

        val times = TIME.findAll(t).filter { free(it.range) }.mapNotNull { timeOf(it, t) }.toList()
        val usedTimes = HashSet<Int>()

        // attach a nearby time to each date ("naalaiku 10am", "Monday 9 AM")
        val withTimes = merged.map { d ->
            // "tonight" alone means 9 PM, but "tonight 8 pm" / "இன்றிரவு 8 மணிக்கு" says when
            val defaultTonight = d.kind == DueMention.Kind.RelativeDay && d.time == TONIGHT
            if (d.time != null && !defaultTonight) return@map d
            val near = times.withIndex()
                .filter { (i, tm) -> i !in usedTimes && gap(d.start, d.end, tm.start, tm.end) <= 24 }
                .minByOrNull { (_, tm) -> gap(d.start, d.end, tm.start, tm.end) }
                ?: return@map d
            usedTimes += near.index
            val tm = near.value
            // "8:00 AM - 3:00 PM": keep the end of the window too
            val endHit = times.withIndex().firstOrNull { (i, other) ->
                i !in usedTimes && other.start > tm.end && other.start - tm.end <= 6 &&
                    RANGE_JOIN.matches(t.substring(tm.end, other.start)) && other.time.isAfter(tm.time)
            }
            endHit?.let { usedTimes += it.index }
            val s = minOf(d.start, tm.start)
            val e = maxOf(d.end, endHit?.value?.end ?: tm.end)
            val window = endHit?.let { " to ${fmtTime(it.value.time)}" }.orEmpty()
            d.copy(
                start = s,
                end = e,
                phrase = text.substring(s, e).trim(),
                time = tm.time,
                endTime = endHit?.value?.time,
                explanation = "${if (defaultTonight) d.explanation.removeSuffix(", ${fmtTime(TONIGHT)}") else d.explanation}, ${fmtTime(tm.time)}$window",
            )
        }.map { d -> laterSameWeekday(d, base) }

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
            unit.startsWith("h") || unit.startsWith("ghant") || OTHER_HOURS.any { unit.startsWith(it) } -> {
                val at = b.plusHours(n.toLong())
                DueMention(m.range.first, m.range.last + 1, m.value.trim(), at.toLocalDate(), at.toLocalTime(), DueMention.Kind.Offset,
                    "${base.label} + $n hours$rangeNote = ${fmtDay(at.toLocalDate())}, ${fmtTime(at.toLocalTime())}")
            }
            unit.startsWith("week") || unit.startsWith("hafte") || unit.startsWith("vaaram") || OTHER_WEEKS.any { unit.startsWith(it) } -> {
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
        val tonight = w.startsWith("tonight") || w.startsWith("aaj raat") || w.startsWith("இன்றிரவு")
        val d = base.at.toLocalDate().plusDays(days.toLong())
        val time = if (tonight) TONIGHT else null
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
        val dayName = dow.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
        // "7 pm Saturday" written on a Saturday means today; "next Saturday" means the one after
        if (today.dayOfWeek == dow && qualifier != "next" && qualifier != "coming") {
            return DueMention(m.range.first, m.range.last + 1, m.value.trim(), today, null, DueMention.Kind.Weekday,
                "$dayName, written on a $dayName = today, ${fmtDay(today)}")
        }
        val d = today.with(TemporalAdjusters.next(dow))
        val label = when (qualifier) { "next" -> "Next"; "this" -> "This"; "coming" -> "Coming"; else -> "The next" }
        return DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Weekday,
            "$label $dayName after ${fmtDay(today)} = ${fmtDay(d)}")
    }

    /** A weekday written in an Indian or other language: the next one after today. */
    private fun otherWeekday(m: MatchResult, base: BaseTime): DueMention? {
        val dow = OTHER_WEEKDAYS[m.groupValues[1]] ?: return null
        val today = base.at.toLocalDate()
        val d = today.with(TemporalAdjusters.next(dow))
        return DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Weekday,
            "The next ${dow.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} (\"${m.value.trim()}\") after ${fmtDay(today)} = ${fmtDay(d)}")
    }

    /**
     * Short Tamil weekdays ("வெள்ளி", "திங்கள்") are also ordinary words (silver, moon), so they
     * count only with "next/this" before them or a day ending after ("வெள்ளிக்கு", "திங்கள் அன்று").
     */
    private fun tamilWeekday(m: MatchResult, base: BaseTime): DueMention? {
        val g = m.groupValues
        if (g[1].isEmpty() && g[3].isEmpty() && g[4].isEmpty()) return null
        val dow = TA_SHORT_WEEKDAYS[g[2]] ?: return null
        val today = base.at.toLocalDate()
        val d = today.with(TemporalAdjusters.next(dow))
        return DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Weekday,
            "The next ${dow.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} (\"${m.value.trim()}\") after ${fmtDay(today)} = ${fmtDay(d)}")
    }

    /** "25ஆம் தேதி", "25 तारीख", "on the 26th": a day of the month with no month, so the next one coming. */
    private fun dayOfMonth(m: MatchResult, base: BaseTime): DueMention? {
        val day = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() ?: return null
        if (day !in 1..31) return null
        val today = base.at.toLocalDate()
        var month = today.withDayOfMonth(1)
        if (day < today.dayOfMonth) month = month.plusMonths(1)
        // the 31st in a 30-day month: the next month that has one
        while (day > month.lengthOfMonth()) month = month.plusMonths(1)
        val d = month.withDayOfMonth(day)
        val suffix = when { day in 11..13 -> "th"; day % 10 == 1 -> "st"; day % 10 == 2 -> "nd"; day % 10 == 3 -> "rd"; else -> "th" }
        return DueMention(m.range.first, m.range.last + 1, m.value.trim(), d, null, DueMention.Kind.Absolute,
            "The $day$suffix, no month written: the next one from ${fmtDay(today)} = ${fmtDay(d)}")
    }

    /** "27 டிசம்பர்", "26 दिसंबर", "22 de diciembre". */
    private fun otherDate(m: MatchResult, base: BaseTime): DueMention? {
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = OTHER_MONTHS[m.groupValues[2]] ?: return null
        return absolute(m, day, month, m.groupValues[3].toIntOrNull(), base)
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
            g["h3"] != null -> { hour = g["h3"]!!.value.toInt(); minute = g["m3"]?.value?.toInt() ?: 0 }
            g["h4"] != null -> { hour = g["h4"]!!.value.toInt(); minute = g["m4"]?.value?.toInt() ?: 0 }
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

    /**
     * "Sunday ko wapas kar dunga" written on a Sunday: people say "today" for today, so a bare weekday
     * that is today (no time, or a time already gone) means the same day next week. "this Sunday" and
     * "7 pm Saturday" written on Saturday morning still mean today.
     */
    private fun laterSameWeekday(d: DueMention, base: BaseTime): DueMention {
        val today = base.at.toLocalDate()
        if (d.kind != DueMention.Kind.Weekday || d.date != today) return d
        if (d.phrase.lowercase(Locale.ROOT).contains("this")) return d
        if (d.time != null && d.time.isAfter(base.at.toLocalTime())) return d
        val next = today.plusWeeks(1)
        val dayName = today.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
        val tail = d.time?.let { ", ${fmtTime(it)}" }.orEmpty() + d.endTime?.let { " to ${fmtTime(it)}" }.orEmpty()
        return d.copy(date = next, explanation = "$dayName, written on a $dayName, so the next one = ${fmtDay(next)}$tail")
    }

    /** True when only spaces, commas, brackets or dashes sit between two mentions. */
    private fun onlySeparators(t: String, a: DueMention, b: DueMention): Boolean {
        val s = minOf(a.end, b.end).coerceAtMost(t.length)
        val e = maxOf(a.start, b.start).coerceAtMost(t.length)
        if (e <= s) return true
        return t.substring(s, e).all { it.isWhitespace() || it in ",()-/:." }
    }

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
        "ஒரு" to 1, "ஒன்று" to 1, "இரண்டு" to 2, "ரெண்டு" to 2, "மூன்று" to 3, "மூணு" to 3, "நான்கு" to 4, "நாலு" to 4,
        "ஐந்து" to 5, "அஞ்சு" to 5, "ஆறு" to 6, "ஏழு" to 7, "எட்டு" to 8, "ஒன்பது" to 9, "பத்து" to 10,
    )

    private const val TA_NUMBER = "ஒன்பது|ஒன்று|ஒரு|இரண்டு|ரெண்டு|மூன்று|மூணு|நான்கு|நாலு|ஐந்து|அஞ்சு|ஆறு|ஏழு|எட்டு|பத்து"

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

    private val TODAY_WORDS = listOf("today", "tonight", "indru", "inniku", "innaiku", "aaj", "இன்று", "இன்னைக்கு", "இன்றைக்கு", "இன்றிரவு", "இன்னிக்கு", "आज",
        "ఈరోజు", "ఈ రోజు", "ಇಂದು", "ഇന്ന്", "আজ", "heute", "aujourd'hui", "hoy")
    private val DAY_AFTER_WORDS = listOf("day after tomorrow", "parso", "parson", "naalanniku", "naalanikku", "nalanniku", "நாளை மறுநாள்", "நாளைமறுநாள்", "நாளன்னைக்கு", "நாளனைக்கு", "परसों",
        "ఎల్లుండి", "ನಾಡಿದ್ದು", "മറ്റന്നാൾ", "পরশু", "übermorgen", "après-demain", "pasado mañana")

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
            // Indian scripts: Tamil, Telugu, Kannada, Malayalam and Bengali take endings; Hindi कल/आज must stand alone (not आजकल)
            "|$B(?:நாளை மறுநாள்|நாளைமறுநாள்|நாளன்னைக்கு|நாளனைக்கு|நாளை|இன்னைக்கு|இன்றைக்கு|இன்றிரவு|இன்னிக்கு|இன்று|ఎల్లుండి|రేప|ఈరోజు|ఈ రోజు|ನಾಡಿದ್ದು|ನಾಳೆ|ಇಂದು|മറ്റന്നാൾ|നാളെ|ഇന്ന്|আগামীকাল|পরশু)[\\p{L}\\p{M}]*" +
            "|$B(?:परसों|कल|आज|আজ|übermorgen|morgen|après-demain|demain|aujourd'hui|heute|pasado mañana|hoy)$EM",
    )

    private val WEEKDAY = Regex(
        "$B(?:(?:by|on|till|until|before)\\s+)?" +
            "(?:(next|this|coming)\\s+)?" +
            "(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun|" +
            "somvar|mangalvar|budhvar|guruvar|shukravar|shanivar|ravivar|thingal|sevvai|budhan|viyazhan|vyazhan|velli|sani|nyayiru|gnayiru)" +
            "(?:kizhamai|kilamai)?$E",
    )
    private val PRE_WEEKDAY = Regex("^(by|on|till|until|before|this|next|coming)\\s")

    /** What joins the two ends of a time window: "8 AM - 3 PM", "10 to 12", "2 till 4". */
    private val RANGE_JOIN = Regex("\\s*(-|to|till|until|se)\\s*")

    private val TIME = Regex(
        "$B(?:(?<h1>\\d{1,2})(?:[:.](?<m1>\\d{2}))?\\s*(?<ap>am|pm|a\\.m\\.?|p\\.m\\.?)(?![\\p{L}])" +
            "|(?<h2>\\d{1,2}):(?<m2>\\d{2})(?!\\d)" +
            "|(?<h3>\\d{1,2})(?:[.:](?<m3>\\d{2}))?\\s*(?:baje|bje|mani(?:ku|kku|kki)?|o'?clock)$E" +
            "|(?<h4>\\d{1,2})(?:[.:](?<m4>\\d{2}))?\\s*(?:बजे|மணி|గంటల|ಗಂಟೆ|മണിക്ക്|টা|uhr)[\\p{L}\\p{M}]*" +
            "|(?<word>noon|midnight|eod|end of day))",
    )

    private val MORNING = Regex("morning|subah|kaalai|kalai|காலை|सुबह|ఉదయం|ಬೆಳಿಗ್ಗೆ|ಬೆಳಗ್ಗೆ|രാവിലെ|সকাল|morgens|mañana|matin")
    private val EVENING = Regex("evening|night|shaam|sham|raat|saayangalam|sayangalam|iravu|rathiri|raathiri|madhiyam|mathiyam|tonight|" +
        "மாலை|இரவு|இன்றிரவு|மதியம்|பிற்பகல்|சாயங்காலம்|சாயந்திரம்|ராத்திரி|शाम|रात|సాయంత్రం|రాత్రి|ಸಂಜೆ|ರಾತ್ರಿ|വൈകുന്നേരം|രാത്രി|সন্ধ্যা|রাত|abends|tarde|noche|soir")

    // ---------- other languages ----------

    private const val EM = "(?![\\p{L}\\p{M}\\p{N}])"
    private val TONIGHT: LocalTime = LocalTime.of(21, 0)

    private val OTHER_HOURS = listOf("घंट", "மணி நேர", "గంటల్లో", "ಗಂಟೆಗಳಲ್ಲ", "മണിക്കൂ", "ঘণ্টা")
    private val OTHER_WEEKS = listOf("हफ्त", "हफ़्त", "सप्ताह", "வாரத்", "వారాల", "ವಾರದ", "ആഴ്ച", "সপ্তাহ")

    /** "3 வேலை நாட்களில்", "7 कार्य दिवसों में", "5 কার্যদিবসের মধ্যে": the same groups as [OFFSET]. */
    private val OTHER_OFFSET = Regex(
        "$B(\\d{1,3}|$TA_NUMBER)(?:\\s*(?:-|to|से|முதல்)\\s*(\\d{1,3}|$TA_NUMBER))?\\s*" +
            "((?:வேலை|कार्य|कामकाजी|పని|ಕೆಲಸದ|പ്രവൃത്തി|কার্য)\\s*)?" +
            "(நாட்க|நாள|दिन|दिवस|రోజు|రోజుల|దిన|ದಿನ|ദിവസ|দিন|দিবস|" + (OTHER_HOURS + OTHER_WEEKS).joinToString("|") + ")[\\p{L}\\p{M}]*",
    )

    private val OTHER_WEEKDAYS: Map<String, DayOfWeek> = buildMap {
        fun put(d: DayOfWeek, vararg w: String) = w.forEach { put(it, d) }
        put(DayOfWeek.SUNDAY, "ஞாயிற்றுக்கிழமை", "ஞாயிறு", "रविवार", "इतवार", "ఆదివారం", "ಭಾನುವಾರ", "ഞായറാഴ്ച", "রবিবার", "domingo", "dimanche", "sonntag", "الأحد")
        put(DayOfWeek.MONDAY, "திங்கட்கிழமை", "திங்கள்கிழமை", "सोमवार", "సోమవారం", "ಸೋಮವಾರ", "തിങ്കളാഴ്ച", "সোমবার", "lunes", "lundi", "montag", "الاثنين")
        put(DayOfWeek.TUESDAY, "செவ்வாய்க்கிழமை", "मंगलवार", "మంగళవారం", "ಮಂಗಳವಾರ", "ചൊവ്വാഴ്ച", "মঙ্গলবার", "martes", "mardi", "dienstag", "الثلاثاء")
        put(DayOfWeek.WEDNESDAY, "புதன்கிழமை", "बुधवार", "బుధవారం", "ಬುಧವಾರ", "ബുധനാഴ്ച", "বুধবার", "miércoles", "mercredi", "mittwoch", "الأربعاء")
        put(DayOfWeek.THURSDAY, "வியாழக்கிழமை", "गुरुवार", "बृहस्पतिवार", "గురువారం", "ಗುರುವಾರ", "വ്യാഴാഴ്ച", "বৃহস্পতিবার", "jueves", "jeudi", "donnerstag", "الخميس")
        put(DayOfWeek.FRIDAY, "வெள்ளிக்கிழமை", "शुक्रवार", "శుక్రవారం", "ಶುಕ್ರವಾರ", "വെള്ളിയാഴ്ച", "শুক্রবার", "viernes", "vendredi", "freitag", "الجمعة")
        put(DayOfWeek.SATURDAY, "சனிக்கிழமை", "शनिवार", "శనివారం", "ಶನಿವಾರ", "ശനിയാഴ്ച", "শনিবার", "sábado", "samedi", "samstag", "السبت")
    }
    private val OTHER_WEEKDAY = Regex("$B(" + OTHER_WEEKDAYS.keys.sortedByDescending { it.length }.joinToString("|") + ")[\\p{L}\\p{M}]*")

    private val OTHER_MONTHS: Map<String, Int> = buildMap {
        val names = listOf(
            listOf("ஜனவரி", "जनवरी", "జనవరి", "ಜನವರಿ", "ജനുവരി", "জানুয়ারি", "enero", "janvier", "januar"),
            listOf("பிப்ரவரி", "फ़रवरी", "फरवरी", "ఫిబ్రవరి", "ಫೆಬ್ರವರಿ", "ഫെബ്രുവരി", "ফেব্রুয়ারি", "febrero", "février", "februar"),
            listOf("மார்ச்", "मार्च", "మార్చి", "ಮಾರ್ಚ್", "മാർച്ച്", "মার্চ", "marzo", "mars", "märz"),
            listOf("ஏப்ரல்", "अप्रैल", "ఏప్రిల్", "ಏಪ್ರಿಲ್", "ഏപ്രിൽ", "এপ্রিল", "abril", "avril"),
            listOf("மே", "मई", "మే", "ಮೇ", "മേയ്", "মে", "mayo", "mai"),
            listOf("ஜூன்", "जून", "జూన్", "ಜೂನ್", "ജൂൺ", "জুন", "junio", "juin", "juni"),
            listOf("ஜூலை", "जुलाई", "జూలై", "ಜುಲೈ", "ജൂലൈ", "জুলাই", "julio", "juillet", "juli"),
            listOf("ஆகஸ்ட்", "अगस्त", "ఆగస్టు", "ಆಗಸ್ಟ್", "ഓഗസ്റ്റ്", "আগস্ট", "agosto", "août"),
            listOf("செப்டம்பர்", "सितंबर", "सितम्बर", "సెప్టెంబర్", "ಸೆಪ್ಟೆಂಬರ್", "സെപ്റ്റംബർ", "সেপ্টেম্বর", "septiembre", "septembre"),
            listOf("அக்டோபர்", "अक्टूबर", "అక్టోబర్", "ಅಕ್ಟೋಬರ್", "ഒക്ടോബർ", "অক্টোবর", "octubre", "octobre", "oktober"),
            listOf("நவம்பர்", "नवंबर", "नवम्बर", "నవంబర్", "ನವೆಂಬರ್", "നവംബർ", "নভেম্বর", "noviembre", "novembre"),
            listOf("டிசம்பர்", "दिसंबर", "दिसम्बर", "డిసెంబర్", "ಡಿಸೆಂಬರ್", "ഡിസംബർ", "ডিসেম্বর", "diciembre", "décembre", "dezember"),
        )
        names.forEachIndexed { i, ws -> ws.forEach { put(it, i + 1) } }
    }
    private val DAY_OF_MONTH = Regex(
        "$B(?:(?:on|by|before|till|until)\\s+)?the\\s+(\\d{1,2})(?:st|nd|rd|th)$E" +
            "|$B(\\d{1,2})\\s*-?\\s*(?:ஆம்|ம்|வது|am|aam|th)?\\s*" +
            "(?:தேதி|திகதி|तारीख़|तारीख|tarikh|tareekh|taarikh|thethi|thedhi|తేదీ|ತಾರೀಖು|ದಿನಾಂಕ|തീയതി|তারিখ)[\\p{L}\\p{M}]*",
    )

    private val TA_SHORT_WEEKDAYS = mapOf(
        "திங்கள்" to DayOfWeek.MONDAY, "செவ்வாய்" to DayOfWeek.TUESDAY, "புதன்" to DayOfWeek.WEDNESDAY,
        "வியாழன்" to DayOfWeek.THURSDAY, "வெள்ளி" to DayOfWeek.FRIDAY, "சனி" to DayOfWeek.SATURDAY,
    )
    private val TA_WEEKDAY = Regex(
        "$B(?:(அடுத்த|இந்த|வரும்|வர்ற|வருகிற)\\s+)?(திங்கள்|செவ்வாய்|புதன்|வியாழன்|வெள்ளி|சனி)(க்கு|க்குள்|கிழமை)?" +
            "(?:\\s+(அன்று|அன்னைக்கு|அன்னிக்கு))?$EM",
    )

    private val OTHER_DATE = Regex(
        "$B(\\d{1,2})(?:ஆம்|\\.|er)?\\s*(?:de\\s+)?(" + OTHER_MONTHS.keys.sortedByDescending { it.length }.joinToString("|") + ")[\\p{L}\\p{M}]*" +
            "(?:[\\s,]+(?:de\\s+)?(\\d{4}))?",
    )
}

private val DAY_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

fun fmtDay(d: LocalDate): String = DAY_FMT.format(d)
fun fmtTime(t: LocalTime): String = TIME_FMT.format(t).replace(":00 ", " ")
