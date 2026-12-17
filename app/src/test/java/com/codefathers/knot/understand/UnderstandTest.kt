package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.llm.JsonCut
import com.codefathers.knot.understand.tier0.BaseTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class UnderstandTest {

    private val fri11 = BaseTime(LocalDateTime.of(2026, 12, 11, 10, 34), fromMessage = true)
    private val now = LocalDateTime.of(2026, 12, 17, 20, 0) // Thu
    private val refund = "Sorry about that! Your refund of ₹1,249 for order #QB-58213 will be credited to your original payment method in 5-7 working days."

    private fun mk(
        m: Int? = 1, type: String? = null, dir: String? = null, title: String? = null, who: String? = null,
        whenP: String? = null, where: String? = null, updates: String? = null, quote: String? = null,
    ) = ModelKnot(m, type, dir, title, who, whenP, where, updates, quote)

    // ---------- rules alone ----------

    @Test fun refundCardFromRulesAlone() {
        val d = Understand.quick(refund, fri11, fromMe = false)
        assertEquals(CardType.Refund, d.type)
        assertEquals(Direction.OwedToYou, d.direction)
        assertEquals(124900L, d.amountPaise)
        assertEquals(LocalDate.of(2026, 12, 22), d.due!!.date)
        assertEquals("Refund for order QB-58213", d.title)
        assertEquals("OrderId:QB-58213", d.toKnot().refs)
        assertNull(d.blockedReason)
        assertTrue("tier 0 took ${d.tier0Millis} ms", d.tier0Millis < 100)
    }

    @Test fun otpIsBlocked() {
        assertNotNull(Understand.quick("482913 is your OTP for login", fri11).blockedReason)
    }

    @Test fun iouCounterparty() {
        val d = Understand.quick("I owe Arjun 300, will return Sunday", fri11, fromMe = true)
        assertEquals(CardType.Iou, d.type)
        assertEquals("Arjun", d.counterparty)
        assertEquals(30000L, d.amountPaise)
        assertEquals(LocalDate.of(2026, 12, 13), d.due!!.date)
    }

    // ---------- Gemma's reading, checked ----------

    private val chat = Transcript(
        listOf(
            ChatLine("DBMS record submission naalaiku 10am ku, don't forget", "Priya", LocalDateTime.of(2026, 12, 16, 21, 41)),
            ChatLine("ok da, I'll bring the printout", ChatLine.ME, LocalDateTime.of(2026, 12, 16, 21, 45)),
            ChatLine("Venue changed to Seminar Hall 2 for the 4 pm talk", "Rahul", LocalDateTime.of(2026, 12, 17, 14, 15)),
        ),
        now, "WhatsApp", "CSE B 2027", isChat = true,
    )

    @Test fun modelTitleAndContextWin() {
        val d = Reading.draft(chat, mk(1, "task", "you_owe", "DBMS record due 10 AM", "Priya", "naalaiku 10am"), emptyList(), "test", 1)!!
        assertEquals(CardType.Task, d.type)
        assertEquals(Direction.YouOwe, d.direction)
        assertEquals("DBMS record due 10 AM", d.title)
        assertEquals("Priya", d.counterparty)
        assertEquals(LocalDate.of(2026, 12, 17), d.due!!.date) // counted from the message, not from today
        assertEquals(LocalTime.of(10, 0), d.due!!.time)
        assertNull(d.dateNote)
        assertEquals("Priya", d.speaker)
    }

    @Test fun madeUpKnotIsDropped() {
        // name, place and time all missing from the message: Gemma made it up
        assertNull(Reading.draft(chat, mk(3, "event", "none", "Talk moved", "Sundar", "at 5 pm", "Main Auditorium"), emptyList(), "test", 1))
    }

    @Test fun inventedValuesAreDropped() {
        val d = Reading.draft(chat, mk(3, "event", "none", "Talk moved", "Sundar", "4 pm", "Main Auditorium"), emptyList(), "test", 1)!!
        assertNull(d.place)
        assertTrue(d.counterparty != "Sundar") // the invented name never makes it to the card
        assertTrue(d.dropped.containsAll(listOf("who", "where")))
        assertEquals(LocalTime.of(16, 0), d.due!!.time)
    }

    @Test fun placeIsKeptWhenWritten() {
        val d = Reading.draft(chat, mk(3, "event", "none", "Talk moved to Seminar Hall 2", "Rahul", "4 pm", "Seminar Hall 2"), emptyList(), "test", 1)!!
        assertEquals("Seminar Hall 2", d.place)
        assertEquals("Rahul", d.counterparty)
    }

    @Test fun myPromiseIsMine() {
        val d = Reading.draft(chat, mk(2, "task", "owed_to_you", "Bring the printout"), emptyList(), "test", 1)!!
        assertEquals(Direction.YouOwe, d.direction)
    }

    @Test fun oneMessageTwoKnots() {
        val t = Transcript.ofText(
            "Bro I will return your 500 rupees by Sunday evening, promise. Also the DBMS lab record has to be submitted naalaiku 10am ku",
            now, null,
        )
        val loan = Reading.draft(t, mk(1, "iou", "you_owe", "Return ₹500 by Sunday", whenP = "Sunday evening", quote = "I will return your 500 rupees by Sunday evening"), emptyList(), "test", 1)!!
        val lab = Reading.draft(t, mk(1, "task", "you_owe", "Submit DBMS lab record", whenP = "naalaiku 10am", quote = "the DBMS lab record has to be submitted naalaiku 10am ku"), emptyList(), "test", 1)!!
        assertEquals(50000L, loan.amountPaise)
        assertEquals(LocalDate.of(2026, 12, 20), loan.due!!.date)
        assertNull(lab.amountPaise) // the ₹500 belongs to the loan, not the lab record
        assertEquals(LocalDate.of(2026, 12, 18), lab.due!!.date)
        assertEquals(LocalTime.of(10, 0), lab.due!!.time)
        assertTrue(lab.toKnot().sourceText.startsWith("Bro I will")) // the whole message is kept
    }

    @Test fun unknownTimeWordsAreFlagged() {
        val t = Transcript.ofText("pay the hostel fee before the end of term", now, null)
        val d = Reading.draft(t, mk(1, "bill", "you_owe", "Hostel fee", whenP = "end of term"), emptyList(), "test", 1)!!
        assertNull(d.due)
        assertNotNull(d.dateNote)
    }

    @Test fun updatesOnlyKnownKnots() {
        assertEquals(7L, Reading.draft(chat, mk(3, "event", updates = "K7"), listOf(OpenKnot(7, "Rahul talk at 4 pm in Main Auditorium", "Rahul: the talk is at 4 pm in Main Auditorium", null, null)), "test", 1)!!.updatesKnotId)
        assertNull(Reading.draft(chat, mk(3, "event", updates = "K9"), listOf(OpenKnot(7, "Rahul talk at 4 pm in Main Auditorium", "Rahul: the talk is at 4 pm in Main Auditorium", null, null)), "test", 1)!!.updatesKnotId)
    }

    @Test fun badMessageNumberIsIgnored() {
        assertNull(Reading.draft(chat, mk(9, "task"), emptyList(), "test", 1))
    }

    @Test fun promptShowsSpeakersAndTimes() {
        val p = chat.render(listOf(7L to "Talk at 4 PM"))
        assertTrue(p, p.contains("[K7] Talk at 4 PM"))
        assertTrue(p, p.contains("[1] Wed 16 Dec, 9:41 PM, Priya: DBMS"))
        assertTrue(p, p.contains("[2] Wed 16 Dec, 9:45 PM, me: ok da"))
        assertTrue(p, p.contains("Chat: CSE B 2027."))
    }

    @Test fun fallbackPicksUsefulLines() {
        val f = Reading.fallback(chat)
        assertTrue(f.any { it.text.startsWith("Venue") })
        assertTrue(f.any { it.text.startsWith("DBMS") })
    }

    // ---------- reading the screen ----------

    @Test fun chatLayoutKnowsWhoSaidWhat() {
        val w = 1080; val h = 2340
        val nodes = listOf(
            ScreenNode("CSE B 2027", "conversation_contact_name", 180, 120, 700, 180),
            ScreenNode("Yesterday", null, 450, 400, 630, 440),
            ScreenNode("~ Priya", "name_in_group", 60, 480, 300, 520),
            ScreenNode("DBMS record submission naalaiku 10am ku, don't forget", "message_text", 60, 520, 800, 600),
            ScreenNode("9:41 pm", "date", 700, 600, 800, 630),
            ScreenNode("ok da, I'll bring the printout", "message_text", 400, 680, 1000, 740),
            ScreenNode("9:45 pm", "date", 900, 740, 1000, 770),
            ScreenNode("Today", null, 470, 820, 610, 860),
            ScreenNode("Rahul", "name_in_group", 60, 900, 260, 940),
            ScreenNode("Venue changed to Seminar Hall 2 for the 4 pm talk", "message_text", 60, 940, 900, 1020),
            ScreenNode("2:15 pm", "date", 800, 1020, 900, 1050),
        )
        val t = ChatLayout.transcript(nodes, w, h, now, "WhatsApp")
        assertEquals("CSE B 2027", t.chatTitle)
        assertTrue(t.isChat)
        assertEquals(3, t.lines.size)
        assertEquals("Priya", t.lines[0].speaker)
        assertEquals(LocalDateTime.of(2026, 12, 16, 21, 41), t.lines[0].at)
        assertEquals(ChatLine.ME, t.lines[1].speaker)
        assertEquals("Rahul", t.lines[2].speaker)
        assertEquals(LocalDateTime.of(2026, 12, 17, 14, 15), t.lines[2].at)
    }

    // ---------- streaming JSON ----------

    @Test fun completedItemsWhileStreaming() {
        val partial = "{\"knots\":[{\"m\":1,\"title\":\"a {b}\"},{\"m\":2,\"tit"
        assertEquals(listOf("{\"m\":1,\"title\":\"a {b}\"}"), JsonCut.completedItems(partial, "knots"))
        val full = partial + "le\":\"x\"}]}"
        assertEquals(2, JsonCut.completedItems(full, "knots").size)
        assertTrue(JsonCut.completedItems("{\"{\"knots\":[]}", "knots").isEmpty())
    }
}
