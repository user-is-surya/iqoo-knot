package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.promise.Countdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CountdownTest {
    private fun ms(d: LocalDate, h: Int = 0, m: Int = 0) = d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val tied = LocalDate.of(2026, 12, 18)
    private val due = LocalDate.of(2026, 12, 29)

    private fun refund(hasTime: Boolean = false, dueAt: Long = ms(due)) = Knot(
        type = CardType.Refund, direction = Direction.OwedToYou, title = "QuickBite refund", amountPaise = 124900,
        dueAt = dueAt, dueHasTime = hasTime, baseAt = ms(tied, 10), baseFromMessage = true,
        sourceText = "Your refund of Rs 1,249 will be credited in 5-7 working days", createdAt = ms(tied, 10), updatedAt = 0,
    )

    @Test fun daysLeftAndBar() {
        val v = Countdown.view(refund(), ms(LocalDate.of(2026, 12, 25), 12))
        assertEquals("4 days left · due Tue 29 Dec", v.text)
        assertEquals("4d", v.chip)
        assertTrue("about two thirds along, was ${v.permille}", v.permille in 560..640)
        assertFalse(v.late)
        assertFalse(v.ticking)
    }

    @Test fun dueDayAndTomorrow() {
        assertEquals("Due tomorrow · Tue 29 Dec", Countdown.view(refund(), ms(LocalDate.of(2026, 12, 28), 9)).text)
        val today = Countdown.view(refund(), ms(due, 9))
        assertEquals("Due today", today.text)
        assertEquals("Today", today.chip)
    }

    @Test fun lateRefundAsksForFollowUp() {
        val v = Countdown.view(refund(), ms(due.plusDays(2), 10))
        assertEquals("2 days late. Tap to follow up", v.text)
        assertEquals("Late", v.chip)
        assertEquals(1000, v.permille)
        assertTrue(v.late)
    }

    @Test fun lastDayOfATimedDueTicks() {
        val k = refund(hasTime = true, dueAt = ms(due, 18))
        val v = Countdown.view(k, ms(due, 9))
        assertEquals("Due today at 6 PM", v.text)
        assertTrue(v.ticking)
        assertFalse(Countdown.view(k, ms(due.minusDays(2), 9)).ticking)
    }

    @Test fun redrawsAtMidnightOrTheLastDay() {
        val now = ms(LocalDate.of(2026, 12, 25), 12)
        assertEquals(ms(LocalDate.of(2026, 12, 26)) + 60_000L, Countdown.nextRedraw(refund(), now))
        val timed = refund(hasTime = true, dueAt = ms(LocalDate.of(2026, 12, 26), 8))
        val early = refund(hasTime = true, dueAt = ms(LocalDate.of(2026, 12, 26), 6))
        assertEquals("starts ticking 24 h before", ms(LocalDate.of(2026, 12, 25), 6), Countdown.nextRedraw(early, ms(LocalDate.of(2026, 12, 25), 3)))
        assertEquals(ms(LocalDate.of(2026, 12, 26)) + 60_000L, Countdown.nextRedraw(timed, now))
        assertEquals(ms(LocalDate.of(2026, 12, 26), 8) + 1_000L, Countdown.nextRedraw(timed, ms(LocalDate.of(2026, 12, 26), 7)))
    }

    @Test fun onlyOpenKnotsWithADateCount() {
        assertTrue(Countdown.canCount(refund()))
        assertFalse(Countdown.canCount(refund().copy(dueAt = null)))
        assertFalse(Countdown.canCount(refund().copy(status = Status.Done)))
    }
}
