package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.PromiseRecord
import com.codefathers.knot.knots.Status
import com.codefathers.knot.promise.DayPass
import com.codefathers.knot.promise.NightBrief
import com.codefathers.knot.promise.Reminders
import com.codefathers.knot.understand.tier0.BaseTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class HelpersTest {
    private val now = LocalDateTime.of(2026, 12, 17, 20, 0)
    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun knot(type: CardType, dir: Direction, due: LocalDateTime?, time: Boolean = true, who: String? = null,
                     status: Status = Status.Open, doneAt: LocalDateTime? = null, text: String = "x", refs: String = "") = Knot(
        type = type, direction = dir, title = "t", counterparty = who, dueAt = due?.let(::ms), dueHasTime = time, refs = refs,
        baseAt = 0, baseFromMessage = false, sourceText = text, createdAt = 0, updatedAt = 0, status = status, doneAt = doneAt?.let(::ms),
    )

    // ---- Split it
    @Test fun splitWithNames() {
        val d = Understand.quick("I paid 1200 for dinner, split 4 ways with Arjun, Priya and Rahul", BaseTime(now, true), fromMe = true)
        val out = Split.expand(d)!!
        assertEquals(listOf("Arjun", "Priya", "Rahul"), out.map { it.counterparty })
        assertTrue(out.all { it.amountPaise == 30000L && it.type == CardType.Iou && it.direction == Direction.OwedToYou })
        assertEquals("Arjun owes ₹300 for dinner", out[0].title)
    }

    @Test fun splitByCountOnly() {
        val d = Understand.quick("Cab was ₹900, split 3 ways", BaseTime(now, true), fromMe = true)
        assertEquals(listOf("Friend 1", "Friend 2"), Split.expand(d)!!.map { it.counterparty })
    }

    @Test fun someoneElsesSplitIsNotMine() {
        val d = Understand.quick("I paid 1200 for dinner, split 4 ways", BaseTime(now, true), fromMe = false)
        assertNull(Split.expand(d))
    }

    // ---- Promise record
    @Test fun record() {
        val list = listOf(
            knot(CardType.Refund, Direction.OwedToYou, now.minusDays(10), status = Status.Done, doneAt = now.minusDays(11)),
            knot(CardType.Refund, Direction.OwedToYou, now.minusDays(5), status = Status.Done, doneAt = now.minusDays(2)),
            knot(CardType.Refund, Direction.OwedToYou, now.minusDays(1)),
            knot(CardType.Refund, Direction.OwedToYou, now.plusDays(3)),
        )
        val r = PromiseRecord.of("Flipkart", list, ms(now))!!
        assertEquals(1, r.onTime); assertEquals(1, r.late); assertEquals(1, r.stillLate)
        assertEquals("Flipkart: on time 1 of 3, 1 still late", r.line)
    }

    // ---- Night-before brief
    @Test fun briefListsTomorrowOnly() {
        val tomorrow = now.toLocalDate().plusDays(1)
        val (lines, late) = NightBrief.lines(
            listOf(
                knot(CardType.Task, Direction.YouOwe, tomorrow.atTime(10, 0)),
                knot(CardType.Event, Direction.None, tomorrow.atTime(12, 0)),
                knot(CardType.Bill, Direction.YouOwe, now.plusDays(4)),
                knot(CardType.Iou, Direction.OwedToYou, now.minusDays(2)),
            ),
            now.toLocalDate(),
        )
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("10 AM"))
        assertEquals(1, late)
    }

    // ---- Day-of pass
    @Test fun passShowsOnTheDay() {
        val show = knot(CardType.Event, Direction.None, LocalDateTime.of(2026, 12, 19, 19, 15),
            text = "PVR Grand Galada Screen 4 Seats F12, F13 Booking ID WJ7KQ2", refs = "OrderId:WJ7KQ2")
        val (from, to) = DayPass.window(show, ms(now))!!
        assertEquals(ms(LocalDateTime.of(2026, 12, 19, 7, 0)), from)
        assertEquals(ms(LocalDateTime.of(2026, 12, 19, 21, 15)), to)
        val d = DayPass.details(show)
        assertTrue(d.toString(), d.any { it.startsWith("Screen 4") } && d.any { it.startsWith("Seats F12, F13") } && d.any { it == "ID WJ7KQ2" })
        assertNull(DayPass.window(knot(CardType.Task, Direction.YouOwe, now.plusDays(1)), ms(now)))
    }

    // ---- Trial guard
    @Test fun trialIsCaughtAndWarnedEarly() {
        val d = Understand.quick("Your Spotify Premium free trial ends on 24 Dec 2026. You will be charged ₹119.", BaseTime(now, true), fromMe = false)
        assertEquals(CardType.Renewal, d.type)
        assertEquals(LocalDate.of(2026, 12, 24), d.due!!.date)
        val at = Reminders.whenFor(d.toKnot(ms(now)), ms(now))
        assertEquals(ms(LocalDateTime.of(2026, 12, 22, 10, 0)), at)
    }

    // ---- Group catch-up
    private val group = Transcript(
        (1..9).map { ChatLine("msg $it", "Priya", now) } + listOf(
            ChatLine("@Surya can you bring the projector?", "Rahul", now),
            ChatLine("Lab moved to Monday 2 pm", "Sir", now),
        ),
        now, "WhatsApp", "CSE B", isChat = true,
    )

    @Test fun catchUpFindsMentionsAndChecksLines() {
        assertTrue(CatchUp.wanted(group))
        val m = CatchUp.mentions(group, "Surya, Suri")
        assertEquals(1, m.size); assertTrue(m[0].say.startsWith("Rahul:"))
        val ok = CatchUp.checked(group, listOf(11 to "Lab moved to Monday", 11 to "Lab moved to Tuesday 3 pm", 40 to "made up"))
        assertEquals(listOf("Lab moved to Monday"), ok.map { it.say })
    }

    @Test fun differentPeopleNeverMerge() {
        val a = Understand.quick("Arjun owes me 300", BaseTime(now, true), fromMe = true).copy(counterparty = "Arjun")
        val b = a.copy(counterparty = "Priya")
        assertEquals(2, Same.mergeInto(listOf(a), b).size)
        assertNotNull(a)
    }

    @Test fun aPromiseWhoseDateHasPassedIsLateNotDateless() {
        val sat = BaseTime(java.time.LocalDateTime.of(2026, 12, 19, 11, 0), true)
        val late = Understand.quick("ShopKart: Your refund of Rs 799 for order SK-44120 will be credited to your account by 15 Dec 2026.", sat)
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2026, 12, 15), late.due?.date)
        // a past date in plain history is not a due date
        val history = Understand.quick("Your order SK-44120 was delivered on 15 Dec 2026.", sat)
        org.junit.Assert.assertNull(history.due)
    }
}
