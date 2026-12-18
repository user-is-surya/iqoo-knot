package com.codefathers.knot.understand

import com.codefathers.knot.understand.audio.FloatList
import com.codefathers.knot.understand.audio.Pcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VoicePcmTest {
    @Test fun stereo_16bit_becomes_mono() {
        val b = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder())
        b.putShort(16384).putShort(0).putShort(-32768).putShort(-32768).flip()
        val out = FloatList()
        Pcm.downmix(b, 2, false, out)
        val a = out.toArray()
        assertEquals(2, a.size)
        assertEquals(0.25f, a[0], 1e-4f)
        assertEquals(-1f, a[1], 1e-4f)
    }

    @Test fun opus_rate_48k_goes_to_16k_and_keeps_the_tone() {
        val sec = 2
        val x = FloatArray(48_000 * sec) { i -> sin(2 * PI * 300 * i / 48_000).toFloat() } // 300 Hz voice-like tone
        val y = Pcm.resample(x, 48_000, 16_000)
        assertEquals(16_000 * sec, y.size)
        // same tone at the new rate: compare a few samples away from the edges
        for (i in listOf(1000, 5000, 20000)) assertTrue(abs(y[i] - sin(2 * PI * 300 * i / 16_000).toFloat()) < 0.08f)
    }

    @Test fun long_notes_split_into_30_second_clips() {
        val x = FloatArray(16_000 * 75)
        val clips = Pcm.clips(x, 16_000 * 30)
        assertEquals(listOf(480_000, 480_000, 240_000), clips.map { it.size })
    }

    @Test fun wav_header_is_16k_mono_16bit() {
        val w = Pcm.wav(FloatArray(16_000), 16_000)
        assertEquals(44 + 32_000, w.size)
        val b = ByteBuffer.wrap(w).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals("WAVE", String(w, 8, 4))
        assertEquals(1, b.getShort(22).toInt()) // mono
        assertEquals(16_000, b.getInt(24))
        assertEquals(16, b.getShort(34).toInt())
    }
}
