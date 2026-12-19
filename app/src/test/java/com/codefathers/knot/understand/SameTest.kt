package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.promise.Reminders
import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Extractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class SameTest {

    private fun at(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m)
    private val chat = Transcript(
        listOf(
            ChatLine("DBMS record submission naalaiku 10am, everyone bring it", "Priya", at(16, 21, 41)),
            ChatLine("Reminder guys: DBMS record tomorrow 10am, don't forget!!", "Priya", at(16, 23, 2)),
            ChatLine("OS record also due on Monday", "Rahul", at(16, 23, 10)),
            ChatLine("Fee payment last date 20 Dec, pay to hostel@okaxis", "Warden", at(17, 9, 0)),
        ),
        now = at(17, 10), appLabel = "WhatsApp", chatTitle = "CSE B", isChat = true,
    )

    private fun mk(m: Int, type: String, dir: String, title: String, whenP: String? = null) =
        ModelKnot(m, type, dir, title, null, whenP, null, null, null)

    private fun draft(k: ModelKnot, open: List<OpenKnot> = emptyList()) = Reading.draft(chat, k, open, "test", 1)!!

    @Test fun reminderMergesIntoOneKnot() {
        val first = draft(mk(1, "task", "you_owe", "Submit DBMS record", "naalaiku 10am"))
        val again = draft(mk(2, "task", "you_owe", "DBMS record reminder", "tomorrow 10am"))
        val merged = Same.mergeInto(listOf(first), again)
        assertEquals(1, merged.size)
        assertEquals(2, merged[0].mentions)
        assertEquals(LocalDate.of(2026, 12, 17), merged[0].due!!.date)
    }

    @Test fun twoKnotsFromOneMessageStayApart() {
        val one = Transcript(
            listOf(ChatLine("Dinner at Hotel Saravana Bhavan, T Nagar on 23 Dec at 8 pm. Call Ravi 98840 12345.", null, at(19, 12))),
            now = at(19, 12), appLabel = "Shell", chatTitle = null, isChat = false,
        )
        fun d(type: String, title: String) = Reading.draft(one, ModelKnot(1, type, "you_owe", title, null, "23 Dec 8 pm", null, null, null), emptyList(), "test", 1)!!
        val dinner = d("event", "Dinner at Saravana Bhavan")
        val call = d("task", "Call Ravi")
        assertEquals(2, Same.mergeInto(listOf(dinner), call).size)
        // the model saying the same thing twice still folds into one
        assertEquals(1, Same.mergeInto(listOf(dinner), d("event", "Dinner at Saravana Bhavan T Nagar")).size)
    }

    @Test fun theMoneyStaysOnTheMoneyKnot() {
        val one = Transcript(
            listOf(ChatLine("Hey this is Arjun, I will pay you back the 300 rupees on Sunday evening, also the lab record is due Monday 10 am", "Arjun", at(19, 12))),
            now = at(19, 12), appLabel = "Voice note", chatTitle = null, isChat = false,
        )
        fun d(type: String, dir: String, title: String, w: String) = Reading.draft(one, ModelKnot(1, type, dir, title, null, w, null, null, null), emptyList(), "test", 1)!!
        assertEquals(30000L, d("iou", "owed_to_you", "Arjun pays you back", "Sunday evening").amountPaise)
        assertNull(d("task", "you_owe", "Submit lab record", "Monday 10 am").amountPaise)
    }

    @Test fun differentRecordsStayApart() {
        val dbms = draft(mk(1, "task", "you_owe", "Submit DBMS record", "naalaiku 10am"))
        val os = draft(mk(3, "task", "you_owe", "Submit OS record", "Monday"))
        assertEquals(2, Same.mergeInto(listOf(dbms), os).size)
    }

    @Test fun sameThingAlreadyTiedIsFlagged() {
        val open = listOf(OpenKnot(4, "Submit DBMS record", "DBMS record submission naalaiku 10am", LocalDate.of(2026, 12, 17), null))
        val d = draft(mk(2, "task", "you_owe", "DBMS record reminder", "tomorrow 10am"), open)
        assertEquals(4L, d.updatesKnotId)
        assertTrue(d.alreadyTied)
    }

    @Test fun unrelatedOpenKnotIsLeftAlone() {
        val open = listOf(OpenKnot(4, "Return ₹500 to Arjun", "I'll return 500 Sunday", LocalDate.of(2026, 12, 20), null))
        val d = draft(mk(3, "task", "you_owe", "Submit OS record", "Monday"), open)
        assertNull(d.updatesKnotId)
        assertFalse(d.alreadyTied)
    }

    @Test fun pollIsAVote() {
        val d = Understand.quick("POLL: Farewell venue?\nSelect one or more\nBeach\nRooftop\nView votes", BaseTime(at(17, 9), true), fromMe = false)
        assertEquals(CardType.Poll, d.type)
        assertEquals(Direction.YouOwe, d.direction)
    }

    @Test fun upiIdIsNotAnEmail() {
        val e = Extractors.extract("pay to hostel@okaxis or mail warden@college.edu")
        assertEquals("hostel@okaxis", e.single { it.kind == Entity.Kind.UpiId }.value)
        assertEquals("warden@college.edu", e.single { it.kind == Entity.Kind.Email }.value)
    }

    private fun knot(type: CardType, dir: Direction, due: LocalDateTime?, hasTime: Boolean) = Knot(
        type = type, direction = dir, title = "x",
        dueAt = due?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli(), dueHasTime = hasTime,
        baseAt = 0, baseFromMessage = false, sourceText = "x", createdAt = 0, updatedAt = 0,
    )
    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun remindersFireAtTheRightTime() {
        val now = ms(at(17, 8))
        assertEquals(ms(at(18, 9, 30)), Reminders.whenFor(knot(CardType.Task, Direction.YouOwe, at(18, 10), true), now))
        assertEquals(ms(at(19, 9)), Reminders.whenFor(knot(CardType.Refund, Direction.OwedToYou, at(19, 23, 59), false), now))
        assertNotNull(Reminders.whenFor(knot(CardType.Event, Direction.None, at(18, 16), true), now))
        assertNull(Reminders.whenFor(knot(CardType.Note, Direction.None, at(18, 16), true), now))
        assertNull(Reminders.whenFor(knot(CardType.Task, Direction.YouOwe, at(16, 10), true), now))
    }

    @org.junit.Test fun differentWifiIsNotTheSameKnot() {
        val now = java.time.LocalDateTime.of(2026, 12, 19, 16, 0)
        val priya = Understand.quick("Priya flat wifi - name: PriyaFlat_5G password: mango2026", BaseTime(now, true), fromMe = false)
        val rahulKnot = OpenKnot(7, "Rahul home wifi", "Rahul home wifi - name: RahulHome_5G password: sunflower42", null, null, refs = listOf("RahulHome_5G", "sunflower42"))
        org.junit.Assert.assertNull(Same.matchOpen(priya, listOf(rahulKnot)))
        val sameAgain = OpenKnot(8, "Priya flat wifi", "Priya flat wifi - name: PriyaFlat_5G password: mango2026", null, null, refs = listOf("PriyaFlat_5G", "mango2026"))
        org.junit.Assert.assertEquals(8L, Same.matchOpen(priya, listOf(sameAgain))?.id)
    }
}
