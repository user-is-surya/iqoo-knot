package com.codefathers.knot.understand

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
}
