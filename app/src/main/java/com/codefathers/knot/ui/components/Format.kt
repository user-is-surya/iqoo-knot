package com.codefathers.knot.ui.components

import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class DueTone { Late, Soon, Later }

data class DueLabel(val text: String, val sub: String?, val tone: DueTone)

fun localOf(millis: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

/** "Due today, 10 AM" / "Due Tue 22 Dec" + "in 5 days" / "2 days late". */
fun dueLabel(dueAt: Long, hasTime: Boolean, now: LocalDateTime = LocalDateTime.now()): DueLabel {
    val due = localOf(dueAt)
    val days = ChronoUnit.DAYS.between(now.toLocalDate(), due.toLocalDate())
    val time = if (hasTime) ", ${fmtTime(due.toLocalTime())}" else ""
    val late = if (hasTime) due.isBefore(now) else days < 0
    return when {
        late && days < 0 -> DueLabel("${-days} day${if (days < -1) "s" else ""} late", "was due ${fmtDay(due.toLocalDate())}$time", DueTone.Late)
        late -> DueLabel("Late today", "was due at ${fmtTime(due.toLocalTime())}", DueTone.Late)
        days == 0L -> DueLabel("Due today$time", null, DueTone.Soon)
        days == 1L -> DueLabel("Due tomorrow$time", null, DueTone.Soon)
        else -> DueLabel("Due ${fmtDay(due.toLocalDate())}$time", "in $days days", DueTone.Later)
    }
}

fun rupees(paise: Long): String = Extractors.formatRupees(paise)
