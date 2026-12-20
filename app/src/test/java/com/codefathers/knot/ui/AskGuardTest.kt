package com.codefathers.knot.ui

import com.codefathers.knot.ui.ask.AskGuard
import com.codefathers.knot.understand.Ask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AskGuardTest {
    @Test fun withFewKnotsOnlyAClearMeaningHitCounts() {
        // one refund saved, "gas booking" scores it 0.62: that's not an answer
        assertTrue(AskGuard.meaningful(listOf(1L to 0.62f), knotCount = 1).isEmpty())
        assertEquals(1, AskGuard.meaningful(listOf(1L to 0.80f), knotCount = 1).size)
        // with more knots the spread check in Meaning.nearest already did the work
        assertEquals(1, AskGuard.meaningful(listOf(1L to 0.62f), knotCount = 6).size)
    }

    @Test fun noMatchSaysWhatWasAskedAbout() {
        assertEquals("Nothing about gas booking in your knots yet.", AskGuard.noMatch("gas booking eppo varum?"))
        assertEquals(Ask.NO_MATCH, AskGuard.noMatch("what is it?"))
    }
}
