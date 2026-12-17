package com.codefathers.knot.understand

import com.codefathers.knot.act.Actions
import com.codefathers.knot.knots.CardType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The things Surya hit on the M35 on Dec 17. */
class RegressionTest {
    private val now = LocalDateTime.of(2026, 12, 17, 18, 8)

    // a group where the sender's name came through as its own line
    private val chat = Transcript(
        listOf(
            ChatLine("Amma", null, now.minusMinutes(9)),
            ChatLine("doc appointment at 12 pm this sunday", null, now.minusMinutes(9)),
        ),
        now, "WhatsApp", "Family", isChat = true,
    )

    @Test fun nameLineIsNotTheMessage() {
        val k = ModelKnot(1, "event", "none", "Doctor appointment", null, "12 pm this sunday", null, null, null)
        val d = Reading.draft(chat, k, emptyList(), "test", 1)!!
        assertEquals("doc appointment at 12 pm this sunday", d.text)
        assertEquals(LocalDate.of(2026, 12, 20), d.due!!.date)
        assertEquals(CardType.Event, d.type)
    }

    @Test fun nameLineWithoutAnchorsMovesToTheMessage() {
        val k = ModelKnot(1, "event", "none", "Doctor appointment", null, null, null, null, null)
        assertEquals(1, Reading.lineFor(chat, k))
    }

    @Test fun ticketNeverTouchesAWhatsAppKnot() {
        val wa = OpenKnot(7, "Doctor appointment", "doc appointment at 12 pm this sunday", LocalDate.of(2026, 12, 20), null, "Family", "com.whatsapp")
        val ticket = "PVR Grand Galada AVATAR Sat, 19 Dec | 07:15 PM Screen 4 Booking ID: WJ7KQ2"
        assertTrue(Same.relevant(listOf(wa), isChat = false, chat = null, source = "com.sec.android.gallery3d", text = ticket).isEmpty())
        // same chat: still matched
        assertEquals(1, Same.relevant(listOf(wa), isChat = true, chat = "Family", source = "com.whatsapp", text = "").size)
        // another chat: not
        assertTrue(Same.relevant(listOf(wa), isChat = true, chat = "CSE B", source = "com.whatsapp", text = "").isEmpty())
    }

    @Test fun ticketSharingABookingIdIsTheSameThing() {
        val k = OpenKnot(3, "Avatar at PVR", "Booking ID: WJ7KQ2", null, null, null, "com.google.android.gm", listOf("WJ7KQ2"))
        assertEquals(1, Same.relevant(listOf(k), false, null, null, "Booking ID: WJ7KQ2 Screen 4").size)
    }

    @Test fun gemmaPointerMustMakeSense() {
        val wa = OpenKnot(7, "Return ₹500 to Arjun", "I'll return 500 Sunday", null, null, "Family", "com.whatsapp")
        val k = ModelKnot(2, "event", "none", "Doctor appointment", null, "12 pm this sunday", null, "K7", null)
        assertNull(Reading.draft(chat, k, listOf(wa), "test", 1)!!.updatesKnotId)
    }

    @Test fun onlyRealPlacesGetDirections() {
        assertTrue(Actions.onTheMap("Apollo Vanagaram"))
        assertTrue(Actions.onTheMap("PVR Grand Galada"))
        assertTrue(Actions.onTheMap("Phoenix Marketcity"))
        assertFalse(Actions.onTheMap("Seminar Hall 2"))
        assertFalse(Actions.onTheMap("lab 3"))
    }
}
