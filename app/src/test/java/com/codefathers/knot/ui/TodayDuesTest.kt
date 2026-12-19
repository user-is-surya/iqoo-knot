package com.codefathers.knot.ui

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.widget.TodayDues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class TodayDuesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 18)
    private val now = today.atTime(14, 0)
    private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    private var nextId = 1L
    private fun knot(
        title: String, due: LocalDateTime?, hasTime: Boolean = false, dir: Direction = Direction.YouOwe,
        status: Status = Status.Open, amount: Long? = null, sensitive: Boolean = false, snoozed: LocalDateTime? = null,
    ) = Knot(
        id = nextId++, type = CardType.Task, direction = dir, title = title, amountPaise = amount,
        dueAt = due?.let(::ms), dueHasTime = hasTime, baseAt = ms(now), baseFromMessage = false,
        sourceText = title, status = status, createdAt = 0, updatedAt = 0, sensitive = sensitive, snoozedUntil = snoozed?.let(::ms),
    )

    @Test fun lateFirstThenTodayTimedThenUntimed() {
        val a = knot("Lab record", today.atTime(23, 59))
        val b = knot("EB bill", today.minusDays(2).atTime(23, 59), amount = 84000)
        val c = knot("Call Arjun", today.atTime(18, 0), hasTime = true)
        val d = knot("Dentist", today.atTime(10, 0), hasTime = true)
        val p = TodayDues.pick(listOf(a, b, c, d), now, zone = zone)
        assertEquals(listOf("EB bill", "Dentist", "Call Arjun", "Lab record"), p.rows.map { it.title })
        assertEquals("You owe · ₹840 · 2 days late", p.rows[0].line)
        assertEquals("You owe · late since 10 AM", p.rows[1].line)
        assertEquals("You owe · 6 PM", p.rows[2].line)
        assertEquals("You owe · today", p.rows[3].line)
        assertEquals(2, p.late)
        assertEquals(2, p.dueToday)
        assertEquals(0, p.more)
        assertNull(p.next)
    }

    @Test fun capsRowsAndCountsTheRest() {
        val many = (1..6).map { knot("Thing $it", today.atTime(23, 59)) }
        val p = TodayDues.pick(many, now, max = 4, zone = zone)
        assertEquals(4, p.rows.size)
        assertEquals(2, p.more)
    }

    @Test fun clearDayShowsTheNextOne() {
        val later = knot("QuickBite refund", today.plusDays(4).atTime(23, 59), dir = Direction.OwedToYou)
        val tomorrow = knot("Hall ticket", today.plusDays(1).atTime(9, 0), hasTime = true)
        val done = knot("Old", today.atTime(23, 59), status = Status.Done)
        val p = TodayDues.pick(listOf(later, tomorrow, done), now, zone = zone)
        assertEquals(0, p.rows.size)
        assertEquals("Hall ticket", p.next?.title)
        assertEquals("You owe · tomorrow", p.next?.line)
    }

    @Test fun privateKnotsHideTheirDetails() {
        val k = knot("Loan EMI to Ravi", today.atTime(23, 59), amount = 500000, sensitive = true)
        val r = TodayDues.pick(listOf(k), now, zone = zone).rows.single()
        assertEquals("A private knot", r.title)
        assertEquals("You owe · today", r.line)
    }

    @Test fun snoozedKnotsWaitAndComeBack() {
        val k = knot("Pay rent", today.atTime(23, 59), snoozed = today.atTime(16, 0))
        assertEquals(0, TodayDues.pick(listOf(k), now, zone = zone).rows.size)
        assertEquals(today.atTime(16, 0), TodayDues.nextRedraw(listOf(k), now, zone))
        assertEquals(1, TodayDues.pick(listOf(k), today.atTime(16, 1), zone = zone).rows.size)
    }

    @Test fun redrawsWhenATimedKnotTurnsLateElseAtMidnight() {
        val c = knot("Call Arjun", today.atTime(18, 0), hasTime = true)
        assertEquals(today.atTime(18, 1), TodayDues.nextRedraw(listOf(c), now, zone))
        val untimed = knot("Lab record", today.atTime(23, 59))
        assertEquals(today.plusDays(1).atStartOfDay(), TodayDues.nextRedraw(listOf(untimed), now, zone))
    }
}
