package com.codefathers.knot.ui.widget

import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * What the home-screen widget shows: everything late or due today, most urgent first. When the
 * day is clear it says so and names the next thing coming, so the widget is never just empty.
 */
object TodayDues {
    enum class Tone { Late, Today, Next }

    data class Row(
        val id: Long,
        val title: String,
        /** "You owe · 6 PM", "Owed to you · 2 days late". */
        val line: String,
        val tone: Tone,
        val direction: Direction,
    )

    data class Pick(val rows: List<Row>, val more: Int, val next: Row?, val dueToday: Int, val late: Int)

    fun pick(open: List<Knot>, now: LocalDateTime, max: Int = 4, zone: ZoneId = ZoneId.systemDefault()): Pick {
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        val today = now.toLocalDate()
        val live = open.filter { it.status == Status.Open && it.dueAt != null && (it.snoozedUntil ?: 0L) <= nowMs }
        fun local(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
        fun isLate(k: Knot): Boolean {
            val due = local(k.dueAt!!)
            return if (k.dueHasTime) due.isBefore(now) else due.toLocalDate().isBefore(today)
        }
        val late = live.filter(::isLate).sortedBy { it.dueAt }
        val todays = live.filter { !isLate(it) && local(it.dueAt!!).toLocalDate() == today }
            .sortedWith(compareBy<Knot>({ !it.dueHasTime }, { it.dueAt }))
        val urgent = late + todays
        val rows = urgent.take(max).map { k -> row(k, if (k in late) Tone.Late else Tone.Today, now, zone) }
        val next = if (urgent.isEmpty()) {
            live.filter { local(it.dueAt!!).toLocalDate().isAfter(today) }.minByOrNull { it.dueAt!! }?.let { row(it, Tone.Next, now, zone) }
        } else null
        return Pick(rows, (urgent.size - max).coerceAtLeast(0), next, todays.size, late.size)
    }

    private fun row(k: Knot, tone: Tone, now: LocalDateTime, zone: ZoneId): Row {
        val due = LocalDateTime.ofInstant(Instant.ofEpochMilli(k.dueAt!!), zone)
        val days = ChronoUnit.DAYS.between(now.toLocalDate(), due.toLocalDate())
        val whenText = when (tone) {
            Tone.Late -> if (days < 0) "${-days} day${if (days < -1) "s" else ""} late" else "late since ${fmtTime(due.toLocalTime())}"
            Tone.Today -> if (k.dueHasTime) fmtTime(due.toLocalTime()) else "today"
            Tone.Next -> if (days == 1L) "tomorrow" else fmtDay(due.toLocalDate())
        }
        val side = when (k.direction) {
            Direction.OwedToYou -> "Owed to you"
            Direction.YouOwe -> "You owe"
            Direction.None -> k.type.label
        }
        val amount = k.amountPaise?.let { Extractors.formatRupees(it) }
        return Row(
            id = k.id,
            // the widget sits on the home screen: a private knot shows no details there
            title = if (k.sensitive) "A private knot" else k.title,
            line = listOfNotNull(side, amount.takeUnless { k.sensitive }, whenText).joinToString(" · "),
            tone = tone,
            direction = k.direction,
        )
    }

    /** When the widget next needs redrawing with no change to the knots: a timed knot turning late, or midnight. */
    fun nextRedraw(open: List<Knot>, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime {
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay()
        val nowMs = now.atZone(zone).toInstant().toEpochMilli()
        val turns = open.filter { it.status == Status.Open }.flatMap { k ->
            listOfNotNull(
                k.dueAt?.takeIf { k.dueHasTime && it > nowMs }?.plus(60_000L),
                // a snoozed knot comes back on the widget when its snooze ends
                k.snoozedUntil?.takeIf { it > nowMs },
            )
        }
        val turn = turns.minOrNull()?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
        return if (turn != null && turn.isBefore(midnight)) turn else midnight
    }
}
