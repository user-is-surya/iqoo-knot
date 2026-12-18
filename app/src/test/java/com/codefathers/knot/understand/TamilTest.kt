package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.DateEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Tamil script, written the way people type it: spoken verb endings (-ணும், -றேன்), case
 * endings stuck to nouns (கட்டணத்தை, தேதிக்குள்), dates as "25ஆம் தேதி", numbers as words.
 * All made up for this test; none come from eval/holdout.txt.
 */
class TamilTest {

    private val fri18 = BaseTime(LocalDateTime.of(2026, 12, 18, 10, 0), fromMessage = true)

    private fun card(text: String, fromMe: Boolean?) = Understand.quick(text, fri18, fromMe)

    private fun check(text: String, fromMe: Boolean?, type: CardType, dir: Direction, due: LocalDate?, amountRupees: Long? = null, time: LocalTime? = null) {
        val d = card(text, fromMe)
        assertEquals("type: $text (${d.route.reason})", type, d.type)
        assertEquals("direction: $text", dir, d.direction)
        if (due != null) {
            assertNotNull("no date in: $text", d.due)
            assertEquals("due: $text (${d.due?.explanation})", due, d.due!!.date)
        }
        if (time != null) assertEquals("time: $text", time, d.due?.time)
        if (amountRupees != null) assertEquals("amount: $text", amountRupees * 100, d.amountPaise)
    }

    private fun dec(day: Int) = LocalDate.of(2026, 12, day)

    // ---------- must-do and promises ----------

    @Test fun mustSubmitWithVowelSignBeforeEnding() =
        check("நாளைக்கு காலை 10 மணிக்கு லேப் ரெக்கார்டு சமர்ப்பிக்கணும்.", false, CardType.Task, Direction.YouOwe, dec(19), time = LocalTime.of(10, 0))

    @Test fun mustSendByMondaySpoken() =
        check("திங்கள்கிழமைக்குள் அசைன்மென்ட் அனுப்பணும்", false, CardType.Task, Direction.YouOwe, dec(21))

    @Test fun mustWithVendum() =
        check("எல்லோரும் ஐடி கார்டு கொண்டு வர வேண்டும், நாளை காலை 9 மணி", false, CardType.Task, Direction.YouOwe, dec(19))

    @Test fun myPromiseByDayOfMonth() =
        check("நான் 25ஆம் தேதிக்குள் ப்ராஜெக்ட் ரிப்போர்ட் அனுப்புகிறேன்.", true, CardType.Task, Direction.YouOwe, dec(25))

    @Test fun theirPromiseSpokenFuture() =
        check("நான் நாளைக்கு நோட்ஸ் அனுப்பறேன்", false, CardType.Task, Direction.OwedToYou, dec(19))

    // ---------- money between people ----------

    @Test fun iOweSpoken() =
        check("நான் உனக்கு 300 ரூபாய் தரணும், வெள்ளிக்கிழமை தரேன்", true, CardType.Iou, Direction.YouOwe, dec(25), 300)

    @Test fun theyOweMeSpoken() =
        check("நீ எனக்கு 500 தரணும், மறக்காதே", true, CardType.Iou, Direction.OwedToYou, null, 500)

    @Test fun lentMoney() =
        check("நான் உனக்கு 200 கடன் கொடுத்தேன், ஞாயிறு அன்று திருப்பி கொடு", true, CardType.Iou, Direction.OwedToYou, dec(20), 200)

    @Test fun willGiveBackWithSandhi() =
        check("உன் 750 ரூபாய் திங்கள் அன்று திருப்பித் தருவேன்", false, CardType.Iou, Direction.OwedToYou, dec(21), 750)

    // ---------- companies ----------

    @Test fun refundCreditedInWordNumberOfWorkingDays() =
        check("ரீஃபண்ட் தொகை ₹450 இரண்டு வேலை நாட்களில் உங்கள் கணக்கில் வரவு வைக்கப்படும்", null, CardType.Refund, Direction.OwedToYou, dec(22), 450)

    @Test fun moneyWillBeSentBack() =
        check("ரத்து செய்யப்பட்ட ஆர்டருக்கான ₹1,299 திருப்பி அனுப்பப்படும், 5-7 வேலை நாட்களில்.", null, CardType.Refund, Direction.OwedToYou, dec(29), 1299)

    @Test fun billWithCaseEnding() =
        check("உங்கள் கட்டணத்தை 24ஆம் தேதிக்குள் செலுத்தவும். தொகை ₹2,500", null, CardType.Bill, Direction.YouOwe, dec(24), 2500)

    @Test fun rentDue() =
        check("வீட்டு வாடகை ₹12,000, 23ஆம் தேதிக்குள் அனுப்புங்க", false, CardType.Bill, Direction.YouOwe, dec(23), 12000)

    @Test fun orderArrivesToday() =
        check("உங்கள் ஆர்டர் இன்றைக்கு மாலை 6 மணிக்குள் வந்து சேரும்", null, CardType.Delivery, Direction.OwedToYou, dec(18), time = LocalTime.of(18, 0))

    @Test fun callbackSpoken() =
        check("நான் நாளன்னைக்கு கூப்பிடுறேன்", false, CardType.Callback, Direction.OwedToYou, dec(20))

    @Test fun companyWillCall() =
        check("எங்கள் பிரதிநிதி 2 மணி நேரத்தில் உங்களை அழைப்பார்", null, CardType.Callback, Direction.OwedToYou, dec(18), time = LocalTime.of(12, 0))

    // ---------- events, travel, places ----------

    @Test fun meetingNextFridayAfternoon() =
        check("அடுத்த வெள்ளி மதியம் 3 மணிக்கு டீம் சந்திப்பு", false, CardType.Event, Direction.None, dec(25), time = LocalTime.of(15, 0))

    @Test fun examWithDotTime() =
        check("தேர்வு 28ஆம் தேதி காலை 9.30 மணிக்கு", false, CardType.Event, Direction.None, dec(28), time = LocalTime.of(9, 30))

    @Test fun classTonight() =
        check("இன்றிரவு 8 மணிக்கு ஆன்லைன் வகுப்பு இருக்கு", false, CardType.Event, Direction.None, dec(18), time = LocalTime.of(20, 0))

    @Test fun trainTicket() =
        check("சென்னை ரயில் பயணம், PNR 4521367890, பெர்த் S4 32", null, CardType.Travel, Direction.None, null)

    @Test fun addressInTamil() =
        check("12, காந்தி தெரு, பஸ் ஸ்டாண்ட் அருகில், மதுரை 625001", false, CardType.Place, Direction.None, null)

    @Test fun nothingToKeep() = check("சரி, பார்க்கலாம். நன்றி!", false, CardType.Note, Direction.None, null)

    // ---------- the date engine on its own ----------

    @Test fun datesInTamil() {
        fun due(s: String) = DateEngine.due(s, fri18)
        assertEquals(dec(25), due("ஒரு வாரத்தில் முடிக்கணும்")!!.date)
        assertEquals(dec(21), due("மூன்று நாட்களில்")!!.date)
        assertEquals(dec(18), due("இன்றைக்கு")!!.date)
        assertEquals(LocalTime.of(21, 0), due("இன்றிரவு")!!.time)
        assertEquals(dec(20), due("நாளைமறுநாள் காலை")!!.date)
        assertEquals(dec(22), due("செவ்வாய் அன்று")!!.date)
        assertEquals(dec(23), due("அடுத்த புதன்கிழமை")!!.date)
        // the 5th has passed this month: next month
        assertEquals(LocalDate.of(2027, 1, 5), due("5ஆம் தேதி")!!.date)
        assertEquals(dec(31), due("31-ஆம் தேதிக்குள்")!!.date)
        assertEquals(LocalTime.of(19, 0), due("சாயங்காலம் 7 மணிக்கு")!!.time)
        // "silver" is not Friday without a day ending or a "next"
        assertEquals(null, due("வெள்ளி கொலுசு வாங்கினேன்"))
    }
}
