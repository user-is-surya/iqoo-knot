package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.promise.FollowUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FollowUpTest {
    private fun ms(d: LocalDate, h: Int = 0) = d.atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val due = LocalDate.of(2026, 12, 22)

    private fun refund(direction: Direction = Direction.OwedToYou) = Knot(
        type = CardType.Refund, direction = direction, title = "Flipkart refund", counterparty = "Flipkart",
        amountPaise = 124900, dueAt = ms(due), duePhrase = "5-7 working days",
        baseAt = ms(LocalDate.of(2026, 12, 11), 10), baseFromMessage = true,
        sourceText = "Your refund of Rs 1,249 will be credited in 5-7 working days", createdAt = ms(LocalDate.of(2026, 12, 11), 10), updatedAt = 0,
    )

    @Test fun ladderClimbsWithLateness() {
        val k = refund()
        assertEquals(FollowUp.Step.Polite, FollowUp.step(k, due.plusDays(1)))
        assertEquals(FollowUp.Step.Firm, FollowUp.step(k, due.plusDays(3)))
        assertEquals(FollowUp.Step.Complaint, FollowUp.step(k, due.plusDays(8)))
        assertNull(FollowUp.step(k, due.minusDays(1)))
        assertNull("my own promises don't get a follow-up", FollowUp.step(refund(Direction.YouOwe), due.plusDays(3)))
    }

    @Test fun firmDraftQuotesTheirPromise() {
        val d = FollowUp.draft(refund(), FollowUp.Step.Firm, due.plusDays(3))
        assertTrue(d, d.contains("5-7 working days"))
        assertTrue(d, d.contains("₹1,249"))
        assertTrue(d, d.contains("3 days past"))
    }

    @Test fun onlyOffersEnglishWhenItHelps() {
        assertTrue(Lang.isNotEnglish("DBMS record naalaiku 10am ku submit pannanum"))
        assertTrue(Lang.isNotEnglish("kal 5 baje aana bhai"))
        assertTrue(Lang.isNotEnglish("நாளைக்கு 10 மணிக்கு வா"))
        assertFalse(Lang.isNotEnglish("Your refund of Rs 1,249 will be credited in 5-7 working days"))
        assertFalse(Lang.isNotEnglish("Doc appointment at 12 pm this sunday"))
    }
}
