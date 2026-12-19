package com.codefathers.knot.ui

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.ui.elder.SpeakLang
import com.codefathers.knot.ui.elder.Spoken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class SpokenTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDate.of(2026, 12, 18).atTime(11, 0)
    private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    private fun knot(
        title: String, dir: Direction, who: String? = null, amount: Long? = null, due: LocalDateTime? = null,
        hasTime: Boolean = false, place: String? = null, source: String = title, sensitive: Boolean = false,
    ) = Knot(
        type = CardType.Iou, direction = dir, title = title, counterparty = who, amountPaise = amount,
        dueAt = due?.let(::ms), dueHasTime = hasTime, baseAt = ms(now), baseFromMessage = false,
        sourceText = source, place = place, createdAt = 0, updatedAt = 0, sensitive = sensitive,
    )

    @Test fun englishIou() {
        val k = knot("Arjun pays you back", Direction.OwedToYou, "Arjun", 30000, LocalDate.of(2026, 12, 20).atTime(23, 59))
        assertEquals("Arjun pays you back. Arjun owes you 300 rupees. Due on Sunday, 20 December.", Spoken.of(k, SpeakLang.English, now, zone))
    }

    @Test fun tamilBillWithTime() {
        val k = knot("EB bill", Direction.YouOwe, null, 84000, now.toLocalDate().atTime(18, 0), hasTime = true)
        assertEquals("EB bill. நீங்கள் 840 ரூபாய் கட்ட வேண்டும். கடைசி நாள்: இன்று மாலை 6 மணிக்கு.", Spoken.of(k, SpeakLang.Tamil, now, zone))
    }

    @Test fun hindiLateRefund() {
        val k = knot("QuickBite refund", Direction.OwedToYou, "QuickBite", 124900, LocalDate.of(2026, 12, 16).atTime(23, 59))
        val s = Spoken.of(k, SpeakLang.Hindi, now, zone)
        assertTrue(s, s.startsWith("QuickBite refund। QuickBite को आपको 1,249 रुपये देने हैं।"))
        assertTrue(s, s.contains("2 दिन की देरी हो गई है"))
        assertTrue(s, s.contains("16 दिसंबर"))
    }

    @Test fun tomorrowAndPlace() {
        val k = knot("Lab viva", Direction.YouOwe, due = now.plusDays(1).withHour(9).withMinute(30), hasTime = true, place = "Block C")
        assertEquals("Lab viva. This is yours to do. Due tomorrow at 9:30 AM. Place: Block C.", Spoken.of(k, SpeakLang.English, now, zone))
        assertEquals("Lab viva. இது நீங்கள் செய்ய வேண்டியது. கடைசி நாள்: நாளை காலை 9:30 மணிக்கு. இடம்: Block C.", Spoken.of(k, SpeakLang.Tamil, now, zone))
    }

    @Test fun privateKnotDoesNotSayTheName() {
        val k = knot("Loan", Direction.YouOwe, "Ravi", 500000, sensitive = true)
        assertFalse(Spoken.of(k, SpeakLang.English, now, zone).contains("Ravi"))
    }

    @Test fun timeOfDayWords() {
        assertEquals("இரவு 9 மணிக்கு", Spoken.timeWords(LocalTime.of(21, 0), SpeakLang.Tamil))
        assertEquals("दोपहर 12:15 बजे", Spoken.timeWords(LocalTime.of(12, 15), SpeakLang.Hindi))
        assertEquals("at 12 AM", Spoken.timeWords(LocalTime.MIDNIGHT, SpeakLang.English))
    }

    @Test fun guessesTheLanguageOfTheMessage() {
        assertEquals(SpeakLang.Tamil, SpeakLang.guess("நாளைக்கு 300 ரூபாய் தருகிறேன்"))
        assertEquals(SpeakLang.Tamil, SpeakLang.guess("naalaiku 300 tharen da"))
        assertEquals(SpeakLang.Hindi, SpeakLang.guess("कल 5 बजे आना"))
        assertEquals(SpeakLang.Hindi, SpeakLang.guess("kal 5 baje paise wapas"))
        assertEquals(SpeakLang.English, SpeakLang.guess("Your refund of Rs 1,249 will be credited in 5-7 working days"))
    }
}
