package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.DateEngine
import com.codefathers.knot.understand.tier0.DueMention
import com.codefathers.knot.ui.sheet.whenLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What a first-time evaluator hit on the M35 (Dec 20), kept fixed. */
class EvaluatorFixesTest {

    private val sunday = LocalDateTime.of(2026, 12, 20, 10, 0)
    private fun base(at: LocalDateTime) = BaseTime(at, fromMessage = true)

    private val announcement = "Aptitude Model Test - 2\nAll Students\nDate: Saturday, 19-12-2026\nTest Window 8:00 AM - 3:00 PM\nMode: online"

    // ---- dates

    @Test fun aWrittenDateWinsOverItsWeekday() {
        val d = DateEngine.due(announcement, base(sunday))!!
        assertEquals(LocalDate.of(2026, 12, 19), d.date)
        assertEquals(DueMention.Kind.Absolute, d.kind)
        assertEquals(LocalTime.of(8, 0), d.time)
        assertEquals(LocalTime.of(15, 0), d.endTime)
        // the weekday is part of the written date, not a second date a week out
        assertTrue(DateEngine.findAll(announcement, base(sunday)).none { it.date == LocalDate.of(2026, 12, 26) })
    }

    @Test fun aBareWeekdayThatIsTodayMeansNextWeek() {
        assertEquals(LocalDate.of(2026, 12, 27), DateEngine.due("Sunday ko pakka wapas kar dunga", base(sunday))!!.date)
        // but "this Sunday" and a time still to come today mean today
        assertEquals(LocalDate.of(2026, 12, 20), DateEngine.due("this Sunday", base(sunday))!!.date)
        assertEquals(LocalDate.of(2026, 12, 20), DateEngine.due("party at 7 pm Sunday", base(sunday))!!.date)
    }

    @Test fun aTimeWindowKeepsBothEnds() {
        val d = DateEngine.due("Lab open tomorrow 10 am to 12 pm", base(sunday))!!
        assertEquals(LocalTime.of(10, 0), d.time)
        assertEquals(LocalTime.of(12, 0), d.endTime)
    }

    @Test fun gemmaPointingAtTheWeekdayStillGetsTheWrittenDate() {
        // no time on the message: "Saturday" alone would be worked out from today (Sunday) as the 26th
        val t = Transcript(listOf(ChatLine(announcement, "Shivani")), sunday, "WhatsApp", "AI DS A", isChat = true)
        val k = ModelKnot(m = 1, type = "event", dir = "none", title = "Aptitude Model Test 2", who = "Shivani", whenPhrase = "Saturday", where = null, updates = null)
        val d = Reading.draft(t, k, emptyList(), "gemma", null)!!
        assertEquals(LocalDate.of(2026, 12, 19), d.due!!.date)
    }

    // ---- group chats

    @Test fun anAnnouncementWithADateAlwaysGivesACard() {
        val t = Transcript(
            listOf(
                ChatLine("Floodlight Throwball Tournament for all girls from CIT Hostel", "Warden", sunday.minusDays(1)),
                ChatLine("Shivani Ma'am, Class Advisor Ma'am 📣 $announcement", null, sunday.minusDays(2)),
            ),
            sunday, "WhatsApp", "2026 AI & DS A Section", isChat = true,
        )
        val found = Reading.fallback(t)
        val test = found.firstOrNull { it.sourceIndex == 1 }
        assertNotNull(test)
        assertEquals(LocalDate.of(2026, 12, 19), test!!.due!!.date)
        assertFalse("a sender's name is never the title", test.title.contains("Ma'am"))
        // after Gemma kept only the tournament, the announcement still comes back
        val gemmaKept = found.filter { it.sourceIndex == 0 }
        assertEquals(1, Reading.missed(t, gemmaKept).count { it.sourceIndex == 1 })
    }

    @Test fun aPollAlreadyVotedInIsNotAKnot() {
        val voted = PollInfo("Farewell venue?", listOf(PollOption("Beach", 3, mine = true), PollOption("Rooftop", 1, mine = false)), multi = false)
        val open = voted.copy(options = voted.options.map { it.copy(mine = false) })
        val label = PollInfo("Yesterday", open.options, multi = false)
        assertFalse(Reading.openPoll(voted))
        assertTrue(Reading.openPoll(open))
        assertFalse(Reading.openPoll(label))
        val t = Transcript(listOf(ChatLine(voted.describe(), "Priya", sunday, voted), ChatLine("ok", "Rahul", sunday)), sunday, "WhatsApp", "CSE", isChat = true)
        assertTrue(Reading.fallback(t).none { it.type == CardType.Poll })
    }

    @Test fun senderLabelsAreNotTitles() {
        val l = ChatLine("Shivani Ma'am, Class Advisor Ma'am 📣 Test tomorrow", null)
        assertTrue(Reading.senderLike("Shivani Ma'am, Class Advisor Ma'am 📣", l))
        assertFalse(Reading.senderLike("Submit the record to HOD sir", l))
        assertEquals("Test tomorrow 10 am in LH1", Reading.withoutSender("Shivani Ma'am 📣 Test tomorrow 10 am in LH1", null))
        assertEquals("Submit the record to HOD sir by Monday", Reading.withoutSender("Submit the record to HOD sir by Monday", null))
    }

    // ---- one shared message

    @Test fun oneMessageIsSaidOnce() {
        val text = "Bhai kal tak 500 bhej dena, Sunday ko pakka wapas kar dunga"
        val t = Transcript.ofText(text, sunday, null)
        val a = ModelKnot(1, "task", "you_owe", "Send 500 to Bhai", "Bhai", "kal", null, null)
        val b = ModelKnot(1, "iou", "owed_to_you", "Bhai returns 500", "Bhai", "Sunday", null, null)
        val drafts = Reading.drafts(t, listOf(a, b), emptyList(), "gemma", null)
        assertTrue(drafts.all { it.mentions == 1 })
    }

    @Test fun selfAndShellAreNotSources() {
        assertNull(Understand.realSource("com.codefathers.knot", "Knot"))
        assertNull(Understand.realSource("com.android.shell", "Shell"))
        assertEquals("Gmail", Understand.realSource("com.google.android.gm", "Gmail"))
    }

    @Test fun theShopNamedInTheTextIsTheParty() {
        assertEquals("Flipkart", Understand.guessCounterparty("Your refund of Rs 1,249 from flipkart will be credited in 5-7 working days"))
        assertEquals("Flipkart", Understand.guessCounterparty("Flipkart: Refund of Rs 1,249 for order OD43219876 initiated"))
        assertNull(Understand.guessCounterparty("Date: Saturday, 19-12-2026"))
    }

    // ---- chat layout

    @Test fun myShortBubbleIsOnTheRight() {
        // "Bruh" ends at 0.80 of the width, its time stamp at 0.96
        assertTrue(ChatLayout.sideOfRow(left = 700, right = 1040, w = 1080))
        // a long message from someone else, with its time at 0.85
        assertFalse(ChatLayout.sideOfRow(left = 160, right = 919, w = 1080))
    }

    @Test fun moneyToGiveBackIsAnIouWithItsAmount() {
        val t = Transcript.ofText("Sunday ko pakka 500 wapas kar dunga", sunday, null)
        val d = Reading.draft(t, ModelKnot(1, "task", "you_owe", "Return 500 rupees", null, "Sunday", null, null), emptyList(), "gemma", null)
        assertNotNull(d)
        assertEquals(CardType.Iou, d!!.type)
        assertEquals(Direction.YouOwe, d.direction)
        assertNotNull(d.amountPaise)
        // written on a Sunday, "Sunday" is next week's
        assertEquals(LocalDate.of(2026, 12, 27), d.due!!.date)
    }

    // ---- the sheet's words

    @Test fun eventsAreOnPromisesAreDueAndPastIsPast() {
        val today = LocalDate.of(2026, 12, 20)
        fun at(d: Int, h: Int?) = DueMention(0, 1, "x", LocalDate.of(2026, 12, d), h?.let { LocalTime.of(it, 30) }, DueMention.Kind.Absolute, "")
        assertEquals("On Wed 23 Dec, 4:30 PM", whenLine(CardType.Event, at(23, 16), today))
        assertTrue(whenLine(CardType.Refund, at(29, null), today).startsWith("Due "))
        assertTrue(whenLine(CardType.Event, at(19, 8), today).startsWith("This was on "))
    }
}
