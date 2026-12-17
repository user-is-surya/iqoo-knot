package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ScreenSplitterTest {

    private val now = LocalDateTime.of(2026, 12, 17, 20, 0) // Thu

    private val chat = """
        CSE B 2027
        tap here for group info
        Yesterday
        Priya
        DBMS record submission naalaiku 10am ku, don't forget
        9:41 pm
        Today
        Rahul
        Venue changed to Seminar Hall 2 for the 4 pm talk
        2:15 pm
        lol ok
        2:16 pm
        Type a message
    """.trimIndent()

    @Test fun usesDayHeadersAndTimes() {
        val msgs = ScreenSplitter.split(chat, now)
        val dbms = msgs.first { it.text.startsWith("DBMS") }
        assertEquals(LocalDateTime.of(2026, 12, 16, 21, 41), dbms.base.at)
        assertTrue(dbms.base.fromMessage)
        val venue = msgs.first { it.text.startsWith("Venue") }
        assertEquals(LocalDateTime.of(2026, 12, 17, 14, 15), venue.base.at)
    }

    @Test fun picksTheUsefulMessages() {
        val c = ScreenSplitter.candidates(chat, now, "com.whatsapp", "WhatsApp")
        assertEquals(2, c.size)
        val venue = c[0]
        assertEquals(CardType.Event, venue.type)
        assertEquals(LocalTime.of(16, 0), venue.due!!.time)
        val dbms = c[1]
        // "naalaiku" counts from the message (Wed 16 Dec), not from today
        assertEquals(LocalDate.of(2026, 12, 17), dbms.due!!.date)
        assertEquals(LocalTime.of(10, 0), dbms.due!!.time)
    }
}
