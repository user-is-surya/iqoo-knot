package com.codefathers.knot.understand.tier0

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class DateEngineTest {

    private fun msg(y: Int, m: Int, d: Int, h: Int = 10, min: Int = 0) = BaseTime(LocalDateTime.of(y, m, d, h, min), fromMessage = true)

    private val fri11 = msg(2026, 12, 11, 10, 34) // Fri 11 Dec 2026
    private val mon14Night = msg(2026, 12, 14, 21, 10)
    private val thu17 = msg(2026, 12, 17, 15, 0)
    private val fri18 = msg(2026, 12, 18, 11, 0)

    private fun due(text: String, base: BaseTime) = DateEngine.due(text, base)

    @Test fun refundWorkingDaysUsesLaterEnd() {
        val d = due("Your refund of ₹1,249 for order #QB-58213 will be credited in 5-7 working days.", fri11)!!
        assertEquals(LocalDate.of(2026, 12, 22), d.date)
        assertNull(d.time)
        assertEquals("Message sent Fri 11 Dec + 7 working days (the later end of 5-7) = Tue 22 Dec", d.explanation)
    }

    @Test fun businessDaysSkipWeekend() {
        assertEquals(LocalDate.of(2026, 12, 23), due("refund in 2-3 business days", fri18)!!.date)
    }

    @Test fun plainDaysAreCalendarDays() {
        assertEquals(LocalDate.of(2026, 12, 14), due("delivered in 3 days", fri11)!!.date)
    }

    @Test fun enDashRange() {
        assertEquals(LocalDate.of(2026, 12, 22), due("credited in 5–7 working days", fri11)!!.date)
    }

    @Test fun daysAgoIsNotADueDate() {
        assertNull(due("I paid 5 days ago", fri11))
    }

    @Test fun withinHours() {
        val d = due("we will call you back within 24 hours", fri11)!!
        assertEquals(LocalDate.of(2026, 12, 12), d.date)
        assertEquals(LocalTime.of(10, 34), d.time)
    }

    @Test fun tanglishTomorrowWithTime() {
        val d = due("ok sir, naalaiku 10am ku DT report anupidren", mon14Night)!!
        assertEquals(LocalDate.of(2026, 12, 15), d.date)
        assertEquals(LocalTime.of(10, 0), d.time)
        assertTrue(d.explanation, d.explanation.startsWith("Message sent Mon 14 Dec + 1 day (\"naalaiku\") = Tue 15 Dec"))
    }

    @Test fun hinglishKalBaje() {
        val d = due("kal 5 baje aana", thu17)!!
        assertEquals(LocalDate.of(2026, 12, 18), d.date)
        assertEquals(LocalTime.of(17, 0), d.time)
    }

    @Test fun parsoIsTwoDays() {
        assertEquals(LocalDate.of(2026, 12, 19), due("parso milte hain", thu17)!!.date)
    }

    @Test fun tamilScriptTomorrow() {
        assertEquals(LocalDate.of(2026, 12, 18), due("நாளைக்கு காலை 9 மணிக்கு வா", thu17)!!.date)
    }

    @Test fun devanagariKal() {
        assertEquals(LocalDate.of(2026, 12, 18), due("कल मिलते हैं", thu17)!!.date)
    }

    @Test fun weekdayWithTime() {
        val d = due("I'll send the report by Monday 9 AM", thu17)!!
        assertEquals(LocalDate.of(2026, 12, 21), d.date)
        assertEquals(LocalTime.of(9, 0), d.time)
    }

    @Test fun nextFri() {
        val d = due("pickup next Fri", thu17)!!
        assertEquals(LocalDate.of(2026, 12, 18), d.date)
        assertTrue(d.explanation, d.explanation.startsWith("Next Friday"))
    }

    @Test fun bareShortWeekdayNeedsAPreposition() {
        assertNull(due("sun is out", thu17))
        assertEquals(LocalDate.of(2026, 12, 19), due("come on sat", thu17)!!.date)
    }

    @Test fun absoluteWithoutYearPicksClosest() {
        assertEquals(LocalDate.of(2026, 12, 18), due("EB bill due 18 Dec", thu17)!!.date)
        assertEquals(LocalDate.of(2027, 1, 5), due("exam on 5 Jan", thu17)!!.date)
        assertEquals(LocalDate.of(2026, 12, 3), DateEngine.findAll("paid on 3 Dec", thu17).single().date)
    }

    @Test fun monthFirst() {
        assertEquals(LocalDate.of(2026, 12, 24), due("Valid till Dec 24th", thu17)!!.date)
    }

    @Test fun numericIsDayFirst() {
        assertEquals(LocalDate.of(2027, 1, 5), due("last date 05/01/2027", thu17)!!.date)
        assertEquals(LocalDate.of(2026, 12, 20), due("due on 20-12-26", thu17)!!.date)
    }

    @Test fun tonight() {
        val d = due("I'll pay you by tonight", thu17)!!
        assertEquals(LocalDate.of(2026, 12, 17), d.date)
        assertEquals(LocalTime.of(21, 0), d.time)
    }

    @Test fun timeOnlyRollsToTomorrowIfPast() {
        val d = due("send it by 9 am", thu17)!!
        assertEquals(LocalDate.of(2026, 12, 18), d.date)
        assertEquals(LocalTime.of(9, 0), d.time)
    }

    @Test fun moneyIsNotATime() {
        assertNull(due("₹1,249 refunded, ref 412345678901", thu17))
    }

    @Test fun capturedTimeLabel() {
        val d = DateEngine.due("tmrw", BaseTime(LocalDateTime.of(2026, 12, 17, 9, 0), fromMessage = false))
        assertNotNull(d)
        assertTrue(d!!.explanation, d.explanation.startsWith("Saved Thu 17 Dec"))
    }

    @Test fun workingDaysHelper() {
        assertEquals(LocalDate.of(2026, 12, 21), DateEngine.addWorkingDays(LocalDate.of(2026, 12, 18), 1))
    }

    // Indian scripts and other languages, worded differently from eval/messages.txt

    @Test fun nativeTomorrowAndDayAfter() {
        assertEquals(LocalDate.of(2026, 12, 19), due("రేపటి మీటింగ్ మర్చిపోవద్దు", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 19), due("ನಾಳೆ ಸಂಜೆ 6 ಗಂಟೆಗೆ ಬನ್ನಿ", fri18)!!.date)
        assertEquals(LocalTime.of(18, 0), due("ನಾಳೆ ಸಂಜೆ 6 ಗಂಟೆಗೆ ಬನ್ನಿ", fri18)!!.time)
        assertEquals(LocalDate.of(2026, 12, 20), due("മറ്റന്നാൾ പണം തരാം", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 19), due("আগামীকাল দেখা হবে", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 19), due("நாளைக்குள் அனுப்பு", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 19), due("Wir sehen uns morgen", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 19), due("On se voit demain", fri18)!!.date)
    }

    @Test fun hindiWordsInsideOtherWordsAreNotDates() {
        assertNull(due("आजकल बहुत काम है", fri18))
        assertNull(due("कलम कहाँ है?", fri18))
        assertNull(due("সকালে চা খাব", fri18))
    }

    @Test fun nativeWeekdays() {
        assertEquals(LocalDate.of(2026, 12, 21), due("సోమవారం కలుద్దాం", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 23), due("बुधवार को मिलते हैं", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 25), due("வெள்ளிக்கிழமை பார்க்கலாம்", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 24), due("വ്യാഴാഴ്ച വരാം", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 22), due("on se voit mardi", fri18)!!.date)
    }

    @Test fun nativeMonthsAndWorkingDays() {
        assertEquals(LocalDate.of(2027, 1, 5), due("परीक्षा 5 जनवरी को है", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 31), due("31 டிசம்பர் கடைசி நாள்", fri18)!!.date)
        assertEquals(LocalDate.of(2027, 1, 10), due("El pago vence el 10 de enero de 2027", fri18)!!.date)
        // Fri 18 + 4 working days = Thu 24
        assertEquals(LocalDate.of(2026, 12, 24), due("4 పని దినాల్లో వస్తుంది", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 24), due("৪ নয়, 4 কার্যদিবসের মধ্যে", fri18)!!.date)
        // 2-4 working days: the later end
        assertEquals(LocalDate.of(2026, 12, 24), due("2-4 ಕೆಲಸದ ದಿನಗಳಲ್ಲಿ", fri18)!!.date)
        assertEquals(LocalDate.of(2026, 12, 21), due("72 घंटे में", fri18)!!.date)
    }

    @Test fun oClockInIndianScripts() {
        assertEquals(LocalTime.of(9, 0), due("कल सुबह 9 बजे", fri18)!!.time)
        assertEquals(LocalTime.of(19, 0), due("நாளை மாலை 7 மணிக்கு", fri18)!!.time)
        assertEquals(LocalTime.of(10, 0), due("আগামীকাল সকাল 10টায়", fri18)!!.time)
    }

    @Test fun sameWeekdayAsTheMessageIsToday() {
        val sat = msg(2026, 12, 19) // a Saturday
        assertEquals(LocalDate.of(2026, 12, 19), due("party at 7 pm Saturday", sat)!!.date)
        assertEquals(LocalDate.of(2026, 12, 26), due("next Saturday", sat)!!.date)
        assertEquals(LocalDate.of(2026, 12, 20), due("by Sunday", sat)!!.date)
    }
}
