package com.codefathers.knot.ui

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.ui.components.DueTone
import com.codefathers.knot.ui.components.dueLabel
import com.codefathers.knot.ui.components.dueLabelFor
import com.codefathers.knot.ui.components.dueWord
import com.codefathers.knot.ui.components.shownSource
import com.codefathers.knot.ui.components.titleWithoutAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class FormatTest {
    private val now = LocalDateTime.of(2026, 12, 20, 12, 0)
    private fun at(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun eventsAreOnADayNotDue() {
        val d = dueLabelFor(CardType.Event, at(LocalDateTime.of(2026, 12, 23, 16, 30)), true, now)
        assertTrue(d.text, d.text.startsWith("On "))
        assertTrue(d.text, d.text.contains("4:30"))
        assertEquals("Due", dueWord(CardType.Bill))
        assertEquals("On", dueWord(CardType.Travel))
    }

    @Test fun aPastEventIsOverNotLate() {
        val d = dueLabelFor(CardType.Event, at(LocalDateTime.of(2026, 12, 19, 8, 0)), true, now)
        assertTrue(d.text, d.text.startsWith("Was on"))
        assertEquals(DueTone.Later, d.tone)
    }

    @Test fun promisesStillSayDueAndLate() {
        val due = dueLabelFor(CardType.Refund, at(LocalDateTime.of(2026, 12, 29, 0, 0)), false, now)
        assertTrue(due.text, due.text.startsWith("Due "))
        val late = dueLabel(at(LocalDateTime.of(2026, 12, 18, 0, 0)), false, now)
        assertEquals(DueTone.Late, late.tone)
        assertEquals("2 days late", late.text)
    }

    @Test fun knotAndShellAreNotSources() {
        assertNull(shownSource("Knot"))
        assertNull(shownSource("Shell"))
        assertNull(shownSource("com.android.shell"))
        assertNull(shownSource("  "))
        assertNull(shownSource(null))
        assertNull(shownSource("Flipkart", counterparty = "flipkart"))
        assertEquals("WhatsApp", shownSource("WhatsApp", counterparty = "Arjun"))
        assertEquals("Google Messages", shownSource("Google Messages"))
    }

    @Test fun titleDropsTheAmountShownNextToIt() {
        assertEquals("Refund for order OD43219876", titleWithoutAmount("Refund of Rs1,249 for order OD43219876", 124_900))
        assertEquals("Refund for order OD1", titleWithoutAmount("Refund of ₹1,249 for order OD1", 124_900))
        // a different number stays
        assertEquals("Refund of Rs12,490 for order OD1", titleWithoutAmount("Refund of Rs12,490 for order OD1", 124_900))
        // nothing left that reads: keep it
        assertEquals("₹500", titleWithoutAmount("₹500", 50_000))
        assertEquals("Pay rent", titleWithoutAmount("Pay rent", null))
    }
}
