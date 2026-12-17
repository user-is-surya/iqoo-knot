package com.codefathers.knot.understand

import com.codefathers.knot.understand.ocr.PictureReader
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureTest {
    private fun n(t: String, l: Int, top: Int, r: Int) = ScreenNode(t, null, l, top, r, top + 40)

    @Test fun chatScreenshotIsSpotted() {
        val w = 1080
        val lines = listOf(
            n("Priya", 40, 300, 300), n("DBMS record tomorrow 10am", 40, 340, 700), n("9:41 pm", 560, 380, 700),
            n("ok I'll bring it", 500, 460, 1040), n("9:45 pm", 880, 500, 1040),
        )
        assertTrue(PictureReader.looksLikeChat(lines, w))
    }

    @Test fun billIsNotAChat() {
        val w = 1080
        val lines = listOf(
            n("TANGEDCO", 300, 100, 780), n("Consumer No 0123456789", 60, 200, 900),
            n("Amount ₹1,240", 60, 260, 700), n("Due date 20/12/2026", 60, 320, 700),
        )
        assertFalse(PictureReader.looksLikeChat(lines, w))
    }
}
