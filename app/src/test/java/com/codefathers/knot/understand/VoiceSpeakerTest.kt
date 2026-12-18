package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.audio.VoiceNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class VoiceSpeakerTest {

    @Test fun names_from_the_start_of_a_note() {
        assertEquals("Arjun", VoiceNote.speaker("Hey this is Arjun I will pay you back the 300 rupees on Sunday evening"))
        assertEquals("Rahul", VoiceNote.speaker("Hello, Rahul here. The wifi password is changed"))
        assertEquals("Priya", VoiceNote.speaker("Hi, I'm Priya from the placement cell"))
        assertEquals("Karthik", VoiceNote.speaker("main Karthik bol raha hoon, kal 5 baje aana"))
    }

    @Test fun no_name_means_the_users_own_note() {
        assertNull(VoiceNote.speaker("Remind me to pay the EB bill by Monday"))
        assertNull(VoiceNote.speaker("I am going to the bank tomorrow"))
        assertNull(VoiceNote.speaker("It is Monday at 10, the lab record submission"))
        assertNull(VoiceNote.speaker("This is a reminder for the gas booking"))
    }

    @Test fun only_looks_near_the_start() {
        assertNull(VoiceNote.speaker("Submit the record on Monday and bring the hall ticket, the invigilator said that this is Ramesh duty"))
    }

    @Test fun speaker_shows_in_what_gemma_reads() {
        val t = Transcript.ofText("I will pay you back 300 on Sunday", LocalDateTime.of(2026, 12, 18, 19, 45), "voice note", "Arjun")
        assertEquals(true, t.render().contains("[1] Arjun: I will pay you back 300 on Sunday"))
    }

    @Test fun their_pay_back_is_owed_to_you_even_if_gemma_says_otherwise() {
        val now = LocalDateTime.of(2026, 12, 18, 19, 45)
        val t = Transcript.ofText("Hey this is Arjun I will pay you back the 300 rupees on Sunday evening", now, "voice note", "Arjun")
        val k = ModelKnot(1, "task", "you_owe", "Pay Arjun 300 rupees", null, "Sunday evening", null, null, null)
        val d = Reading.draft(t, k, emptyList(), "test", 1)!!
        assertEquals(CardType.Iou, d.type)
        assertEquals(Direction.OwedToYou, d.direction)
        assertEquals("Arjun pays you back", d.title)
        assertEquals(30_000L, d.amountPaise)
    }

    @Test fun own_memo_stays_yours() {
        val now = LocalDateTime.of(2026, 12, 18, 19, 45)
        val t = Transcript.ofText("I will pay you back the 300 rupees on Sunday", now, "voice note", null)
        val k = ModelKnot(1, "iou", "you_owe", "Pay back 300 rupees", null, "Sunday", null, null, null)
        assertEquals(Direction.YouOwe, Reading.draft(t, k, emptyList(), "test", 1)!!.direction)
    }

    @Test fun the_other_thing_on_that_line_stays_a_task() {
        val now = LocalDateTime.of(2026, 12, 18, 19, 45)
        val t = Transcript.ofText("Hey this is Arjun I will pay you back the 300 rupees on Sunday evening also the lab record submission is on Monday at 10 a.m.", now, "voice note", "Arjun")
        val ks = listOf(
            ModelKnot(1, "task", "you_owe", "Pay Arjun 300 rupees", null, "Sunday evening", null, null, null),
            ModelKnot(1, "task", "you_owe", "Submit lab record", null, "Monday at 10 a.m.", null, null, null),
        )
        val ds = Reading.drafts(t, ks, emptyList(), "test", 1)
        assertEquals(2, ds.size)
        val iou = ds.first { it.type == CardType.Iou }
        assertEquals(Direction.OwedToYou, iou.direction)
        assertEquals(20, iou.due!!.date.dayOfMonth)
        val task = ds.first { it.type == CardType.Task }
        assertEquals(Direction.YouOwe, task.direction)
        assertEquals(21, task.due!!.date.dayOfMonth)
    }

    @Test fun ticket_keeps_its_departure_time_when_gemma_points_at_the_date_only() {
        val now = LocalDateTime.of(2026, 12, 18, 22, 0)
        val t = Transcript.ofText("PNR 4521367890 Train 12635 VAIGAI EXP Dt 20-12-2026 MS-MDU Dep 13:40 Coach S4 Berth 32", now, "Messages", null)
        val k = ModelKnot(1, "travel", "none", "Train PNR 4521367890", null, "20-12-2026", null, null, null)
        val d = Reading.draft(t, k, emptyList(), "test", 1)!!
        assertEquals(java.time.LocalDate.of(2026, 12, 20), d.due!!.date)
        assertEquals(java.time.LocalTime.of(13, 40), d.due!!.time)
    }
}
