package com.codefathers.knot.capture

import com.codefathers.knot.capture.spot.Spotter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SpotterTest {
    private val now = LocalDateTime.of(2026, 12, 18, 21, 10)
    private fun worth(text: String) = Spotter.worth(Spotter.read(text, now, "com.whatsapp", "WhatsApp"))

    @Test fun promises_are_noticed() {
        assertTrue(worth("Your refund of Rs.1,249 for order 405-7781234-5563312 has been initiated. It will reach your account in 5-7 working days."))
        assertTrue(worth("I'll pay you back the 500 on Sunday da"))
        assertTrue(worth("Your EB bill of Rs 1,450 is due on 24 Dec"))
        assertTrue(worth("please submit the lab record by Monday 10am"))
    }

    @Test fun chatter_otps_and_scams_are_not() {
        assertFalse(worth("haha ok see you"))
        assertFalse(worth("Your OTP for login is 482910. Do not share it with anyone."))
        assertFalse(worth("Dear customer your KYC has expired, your account will be blocked today. Click http://bit.ly/kyc-upd to update"))
        assertFalse(worth("Good morning everyone"))
    }
}
