package com.codefathers.knot.understand

import com.codefathers.knot.understand.ocr.PictureReader
import com.codefathers.knot.understand.tier0.Grounding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Shapes copied from a real WhatsApp group dump on the M35 (Dec 17), with made-up text. */
class WhatsAppRowsTest {
    private val now = LocalDateTime.of(2026, 12, 17, 19, 11)
    private fun n(t: String, l: Int, top: Int, r: Int, b: Int, desc: Boolean = false, check: Int = -1, checked: Boolean = false) =
        ScreenNode(t, null, l, top, r, b, described = desc, inCheck = check, checked = checked)

    private val rows = listOf(
        // forwarded message: sender header (labelled), "Forwarded", body, time
        listOf(n("~ Rahul Kumar", 161, 258, 827, 300, desc = true), n("Forwarded", 150, 300, 420, 340),
            n("DBMS record submission tomorrow 10am in lab 3", 160, 350, 919, 466), n("11:23 am", 778, 420, 919, 466)),
        // poll: avatar initial, sender + pushname on one line, question, "Select one", options with votes, time, View votes
        listOf(n("P", 23, 977, 102, 1056), n("Priya", 181, 1000, 365, 1054, desc = true), n("~ Priya S", 599, 1006, 899, 1053),
            n("Farewell venue?", 127, 1070, 663, 1154), n("Select one", 161, 1174, 899, 1220),
            n("Beach", 246, 1272, 736, 1333, check = 0, checked = true), n("2", 860, 1284, 899, 1330, check = 0, checked = true),
            n("Rooftop cafe", 246, 1438, 764, 1499, check = 1), n("1", 880, 1450, 899, 1496, check = 1),
            n("Auditorium", 246, 1604, 764, 1665, check = 2), n("1", 880, 1616, 899, 1662, check = 2),
            n("11:24 am", 769, 1741, 910, 1787), n("View votes", 127, 1811, 933, 1950)),
        // next message from the same person: no header
        listOf(n("vote fast guys", 160, 1979, 919, 2040), n("11:49 am", 778, 2000, 919, 2040)),
        // mine, on the right
        listOf(n("done", 700, 2050, 1040, 2090), n("11:50 am", 900, 2060, 1040, 2090)),
    )

    @Test fun sendersBodiesAndPoll() {
        val t = ChatLayout.fromRows(rows, 1080, 2340, now, "WhatsApp", "CSE B")
        assertEquals(4, t.lines.size)
        assertEquals("Rahul Kumar", t.lines[0].speaker)
        assertEquals("DBMS record submission tomorrow 10am in lab 3", t.lines[0].text)
        assertEquals(11, t.lines[0].at!!.hour)

        val p = t.lines[1].poll!!
        assertEquals("Priya", t.lines[1].speaker)
        assertEquals("Farewell venue?", p.question)
        assertEquals(listOf("Beach", "Rooftop cafe", "Auditorium"), p.options.map { it.label })
        assertEquals(listOf(2, 1, 1), p.options.map { it.votes })
        assertTrue(p.options[0].mine)
        assertTrue(t.lines[1].text, t.lines[1].text.startsWith("POLL: Farewell venue?"))

        assertEquals("Priya", t.lines[2].speaker)
        assertEquals(ChatLine.ME, t.lines[3].speaker)
        assertNull(t.lines[0].poll)
    }

    @Test fun copiedExampleTitleIsCaught() {
        val ticket = "INOX Marina Mall / Pushpa 3 (UA) / Sun, 21 Dec | 09:30 PM / Audi 2 / H7, H8 / Booking ID KX92LM"
        assertFalse(Grounding.titleGrounded("Avatar: Fire and Ash at PVR Grand Galada", ticket))
        assertTrue(Grounding.titleGrounded("Pushpa 3 at INOX Marina Mall", ticket))
        assertTrue(Grounding.titleGrounded("Submit DBMS record", "DBMS record tomorrow"))
    }

    @Test fun ticketColumnsStayOnTheirRow() {
        val lines = listOf(
            n("Sun, 21 Dec", 40, 500, 300, 540), n("09:30 PM", 600, 502, 800, 541),
            n("Audi 2", 40, 600, 200, 640), n("H7, H8", 600, 601, 760, 640),
        )
        assertEquals("Sun, 21 Dec  |  09:30 PM\nAudi 2  |  H7, H8", PictureReader.rows(lines))
    }
}
