package com.codefathers.knot.understand

import com.codefathers.knot.capture.sweep.Sweeper
import com.codefathers.knot.understand.tier0.BaseTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SweeperTest {
    private val b = BaseTime(LocalDateTime.of(2026, 12, 17, 18, 0), true)

    @Test fun ticketsBillsAndTripsCount() {
        assertTrue(Sweeper.worthIt(Understand.quick("PVR Grand Galada Show at 7:15 PM on Sat, 19 Dec Screen 4", b)))
        assertTrue(Sweeper.worthIt(Understand.quick("PNR 4521367890 Train 12633 Coach S4 Berth 32", b)))
        assertTrue(Sweeper.worthIt(Understand.quick("Electricity bill ₹1,240 due on 20 Dec 2026", b)))
    }

    @Test fun memesAndOtpsDont() {
        assertFalse(Sweeper.worthIt(Understand.quick("when the code works on the first try", b)))
        assertFalse(Sweeper.worthIt(Understand.quick("482913 is your OTP for login", b)))
    }
}
