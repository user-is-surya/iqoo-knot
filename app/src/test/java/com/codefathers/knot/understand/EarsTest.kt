package com.codefathers.knot.understand

import com.codefathers.knot.understand.audio.Ears
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class EarsTest {
    private fun chunk(amp: Float) = FloatArray(1600) { i -> (amp * sin(2 * PI * 220 * i / 16000.0)).toFloat() }
    private val hiss = chunk(0.003f)
    private val voice = chunk(0.15f)

    private fun run(ears: Ears, vararg parts: Pair<FloatArray, Int>): Ears.Say {
        var last = Ears.Say.Listening
        for ((c, n) in parts) repeat(n) { if (last == Ears.Say.Listening) last = ears.feed(c) }
        return last
    }

    @Test fun stopsAfterAPauseOnceYouSpoke() {
        val e = Ears()
        assertEquals(Ears.Say.Listening, run(e, hiss to 3, voice to 20, hiss to 10))
        assertEquals(Ears.Say.Done, run(e, hiss to 6))
        assertTrue(e.spoke)
    }

    @Test fun givesUpWhenNobodySpeaks() {
        val e = Ears()
        assertEquals(Ears.Say.Nothing, run(e, hiss to 100))
        assertFalse(e.spoke)
    }

    @Test fun shortPausesMidSentenceDontStopIt() {
        val e = Ears()
        assertEquals(Ears.Say.Listening, run(e, hiss to 3, voice to 10, hiss to 8, voice to 10, hiss to 8))
    }

    @Test fun neverPastThirtySeconds() {
        assertEquals(Ears.Say.Full, run(Ears(), hiss to 3, voice to 400))
    }

    @Test fun loudRoomRaisesTheBar() {
        val fan = chunk(0.03f)
        val e = Ears()
        // a fan as loud as quiet speech isn't speech once it's the floor
        assertEquals(Ears.Say.Nothing, run(e, fan to 100))
    }
}
