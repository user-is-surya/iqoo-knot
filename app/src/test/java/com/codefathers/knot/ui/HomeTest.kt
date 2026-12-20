package com.codefathers.knot.ui

import com.codefathers.knot.ui.ledger.Home
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTest {
    @Test fun summaryOnFreshInstallIsTheTagline() {
        assertEquals("Select. Remember. Do.", Home.summary(0, 0, 0))
    }

    @Test fun summaryCountsOpenWeekAndLate() {
        assertEquals("1 open knot", Home.summary(1, 0, 0))
        assertEquals("3 open knots  ·  2 due this week  ·  1 late", Home.summary(3, 2, 1))
        assertEquals("2 open knots  ·  1 late", Home.summary(2, 0, 1))
    }

    @Test fun nextUpOnlyWhenTheListIsLongEnough() {
        assertFalse(Home.showNextUp(0))
        assertFalse(Home.showNextUp(1))
        // with two knots the hero would repeat one of the two rows right below it
        assertFalse(Home.showNextUp(2))
        assertTrue(Home.showNextUp(3))
    }

    @Test fun setupRowOnlyWhileUnfinished() {
        assertEquals("Finish setup (2 of 5)", Home.setupTitle(2, 5))
        assertNull(Home.setupTitle(5, 5))
        assertNull(Home.setupTitle(6, 5))
        assertNull(Home.setupTitle(0, 0))
    }

    @Test fun waysInAreThreePlainLinesWithNoSamples() {
        for (vivo in listOf(true, false)) {
            val lines = Home.waysIn(vivo)
            assertEquals(3, lines.size)
            lines.forEach { line ->
                assertFalse(line, line.contains('—'))
                assertFalse(line, line.contains('₹'))
                assertTrue(line, line.length <= 60)
            }
        }
        assertTrue(Home.waysIn(false)[0].contains("Remember"))
    }

    @Test fun samsungSaysRememberIsUnderTheMenu() {
        val lines = Home.waysIn(vivo = false, samsung = true)
        assertTrue(lines[0], lines[0].contains("⋮") && lines[0].contains("Remember"))
        assertTrue(lines[1], lines[1].contains("side key"))
        assertTrue(Home.waysIn(vivo = true)[1].contains("Quick Settings"))
        lines.forEach { assertTrue(it, it.length <= 60) }
    }
}
