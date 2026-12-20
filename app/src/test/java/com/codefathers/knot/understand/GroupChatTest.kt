package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Hold to Knot on a WhatsApp group, read by the rules alone (no model on the phone): only real
 * things come out, never a card for every date someone typed.
 */
class GroupChatTest {

    private fun at(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m)

    // ---- 1. a busy class group: a deadline repeated by two people, and a venue change

    private val classGroup = Transcript(
        listOf(
            ChatLine("Good evening all", "Priya", at(18, 18, 2)),
            ChatLine("DBMS lab exam on Monday 10 am at LH1. Bring your record.", "Sir", at(18, 18, 10)),
            ChatLine("ok sir", "Rahul", at(18, 18, 15)),
            ChatLine("see you all tomorrow", "Karthik", at(18, 18, 20)),
            ChatLine("Happy birthday Divya!! 🎂", "Kavya", at(18, 19, 0)),
            ChatLine("DBMS lab exam venue changed from LH1 to Seminar Hall 2", "Sir", at(18, 20, 30)),
            ChatLine("Assignment 3 submission deadline is tomorrow 11:59 pm, don't forget", "Priya", at(18, 20, 45)),
            ChatLine("Reminder guys: assignment 3 submission deadline tomorrow 11:59 pm", "Rahul", at(18, 20, 50)),
        ),
        now = at(18, 21), appLabel = "WhatsApp", chatTitle = "CSE B 2027", isChat = true,
    )

    @Test fun busyGroupGivesTheDeadlineAndTheNewVenue() {
        val found = Reading.fallback(classGroup)
        // chit-chat never becomes a card: greetings, "ok sir", "see you tomorrow", birthdays
        assertTrue(found.map { it.sourceIndex }.toString(), found.none { it.sourceIndex in setOf(0, 2, 3, 4) })
        assertEquals(found.joinToString { it.title }, 2, found.size)

        val exam = found.single { it.text.contains("DBMS") }
        assertEquals("Seminar Hall 2", exam.place)
        assertEquals("LH1", exam.replaces)
        assertTrue(exam.title, exam.title.contains("Seminar Hall 2"))
        assertEquals(LocalDate.of(2026, 12, 21), exam.due!!.date) // the Monday from the first message
        assertEquals(LocalTime.of(10, 0), exam.due!!.time)
        assertEquals(2, exam.mentions)

        val assignment = found.single { it.text.contains("ssignment") }
        assertEquals(2, assignment.mentions) // Rahul's reminder folds into Priya's message
        assertEquals(LocalDate.of(2026, 12, 19), assignment.due!!.date)
    }

    // ---- 2. chit-chat with dates in it: nothing to save

    private val chitChat = Transcript(
        listOf(
            ChatLine("Good morning everyone", "Priya", at(19, 8, 0)),
            ChatLine("Anyone coming to the canteen?", "Rahul", at(19, 9, 10)),
            ChatLine("see you all tomorrow!", "Karthik", at(19, 9, 12)),
            ChatLine("Happy birthday Divya!! 🎂🎉", "Kavya", at(19, 9, 20)),
            ChatLine("Yesterday's match was crazy 😂", "Arun", at(19, 9, 25)),
            ChatLine("lol", ChatLine.ME, at(19, 9, 26)),
            ChatLine("Today"),
            ChatLine("12/12/2026"),
            ChatLine("Monday is a holiday right?", "Rahul", at(19, 9, 40)),
            ChatLine("Movie on Saturday?", "Kavya", at(19, 9, 41)),
            ChatLine("9:41 pm"),
        ),
        now = at(19, 10), appLabel = "WhatsApp", chatTitle = "Gang", isChat = true,
    )

    @Test fun chitChatWithDatesGivesNothing() {
        val found = Reading.fallback(chitChat)
        assertTrue(found.joinToString { "${it.sourceIndex}:${it.title}" }, found.isEmpty())
        assertTrue(Reading.nothingReason(chitChat).contains("in passing"))
        // the user can still keep it, as one plain note
        val note = Reading.asNote(chitChat)!!
        assertEquals(CardType.Note, note.type)
        assertEquals("Note from Gang", note.title)
        assertNull(note.due)
        assertFalse(note.toKnot().sourceText.contains("12/12/2026"))
    }

    @Test fun gemmaCantSaveChitChatOrTheAppsLabels() {
        fun mk(m: Int, type: String, title: String, whenP: String? = null) = ModelKnot(m, type, "none", title, null, whenP, null, null, null)
        assertNull(Reading.draft(chitChat, mk(3, "event", "See you tomorrow", "tomorrow"), emptyList(), "test", 1))
        assertNull(Reading.draft(chitChat, mk(7, "event", "Today"), emptyList(), "test", 1))
        assertNull(Reading.draft(chitChat, mk(8, "event", "Date", "12/12/2026"), emptyList(), "test", 1))
        assertNull(Reading.draft(chitChat, mk(5, "note", "Match was crazy"), emptyList(), "test", 1))
    }

    @Test fun gemmaPlanChangeKeepsWhatItReplaced() {
        val k = ModelKnot(6, "event", "none", "DBMS lab exam at Seminar Hall 2", "Sir", null, "Seminar Hall 2", null, null, was = "LH1")
        val d = Reading.draft(classGroup, k, emptyList(), "test", 1)!!
        assertEquals("Seminar Hall 2", d.place)
        assertEquals("LH1", d.replaces)
        // an old value that isn't in the chat is dropped
        val made = Reading.draft(classGroup, k.copy(was = "Main Block"), emptyList(), "test", 1)!!
        assertNull(made.replaces.takeIf { it == "Main Block" })
        assertTrue(made.dropped.contains("was"))
    }

    // ---- 3. money owed, both ways

    private val money = Transcript(
        listOf(
            ChatLine("bro you owe me 300 for the pizza", "Arjun", at(19, 11, 0)),
            ChatLine("Thanks for the treat guys 😄", "Divya", at(19, 11, 5)),
            ChatLine("I owe you 500, will give it on Sunday", "Kavya", at(19, 11, 10)),
            ChatLine("Sunday plan kya hai?", "Rahul", at(19, 11, 20)),
            ChatLine("ok", ChatLine.ME, at(19, 11, 30)),
        ),
        now = at(19, 12), appLabel = "WhatsApp", chatTitle = "Flat 4B", isChat = true,
    )

    @Test fun moneyOwedEitherWay() {
        val found = Reading.fallback(money)
        assertEquals(found.joinToString { it.title }, 2, found.size)

        val pizza = found.single { it.counterparty == "Arjun" }
        assertEquals(CardType.Iou, pizza.type)
        assertEquals(Direction.YouOwe, pizza.direction)
        assertEquals(30000L, pizza.amountPaise)

        val loan = found.single { it.counterparty == "Kavya" }
        assertEquals(CardType.Iou, loan.type)
        assertEquals(Direction.OwedToYou, loan.direction)
        assertEquals(50000L, loan.amountPaise)
        assertEquals(LocalDate.of(2026, 12, 20), loan.due!!.date)
    }

    // ---- the chat app's own labels

    @Test fun appLabelsAreNotMessages() {
        for (s in listOf("Today", "Yesterday", "12/12/2026", "Sat, 19 Dec", "9:41 pm", "December 12, 2026", "3 unread messages", "Monday")) {
            assertTrue(s, ChatLayout.isUiStamp(s))
        }
        for (s in listOf("see you today", "Lab 2", "Monday is a holiday", "submit by 12/12/2026", "300")) {
            assertFalse(s, ChatLayout.isUiStamp(s))
        }
    }

    @Test fun aDateLabelOffToTheSideIsSkipped() {
        val rows = listOf(
            listOf(ScreenNode("Today", null, 40, 300, 200, 340)),
            listOf(ScreenNode("Lab record due tomorrow 10am", null, 60, 400, 800, 460), ScreenNode("9:41 pm", null, 700, 460, 800, 490)),
        )
        val t = ChatLayout.fromRows(rows, 1080, 2340, at(17, 22), "WhatsApp", "CSE B")
        assertEquals(1, t.lines.size)
        assertEquals("Lab record due tomorrow 10am", t.lines[0].text)
    }

    @Test fun aSingleSelectionStillWorksAsBefore() {
        // one text the user picked is not a group: its date is enough
        val one = Reading.fallback(Transcript.ofText("Dentist on 23 Dec", at(19, 12), "Chrome"))
        assertEquals(1, one.size)
        assertNotNull(one[0].due)
    }

    @Test fun aChangedDayIsRemembered() {
        val base = com.codefathers.knot.understand.tier0.BaseTime(at(18, 10), true)
        val old = Understand.quick("Viva on Monday 2 pm", base)
        val new = Understand.quick("Viva on Tuesday 2 pm", base)
        assertNotNull(Same.changedFrom(old, new))
        assertNull(Same.changedFrom(old, old))
    }
}
