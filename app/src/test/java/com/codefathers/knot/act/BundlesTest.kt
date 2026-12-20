package com.codefathers.knot.act

import com.codefathers.knot.act.Bundles.Step
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.promise.LeaveBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BundlesTest {
    private fun ms(d: LocalDate, h: Int = 0, m: Int = 0) = d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val day = LocalDate.of(2026, 12, 24)

    private fun knot(
        type: CardType, direction: Direction = Direction.None, title: String = "Train to Madurai", text: String = "",
        hasTime: Boolean = true, place: String? = null, refs: String = "",
    ) = Knot(
        type = type, direction = direction, title = title, dueAt = ms(day, 6, 15), dueHasTime = hasTime, place = place,
        refs = refs, baseAt = 0, baseFromMessage = false, sourceText = text, createdAt = ms(LocalDate.of(2026, 12, 18), 10), updatedAt = 0,
    )

    private val train = knot(
        CardType.Travel, text = "PNR 4521367890 Train 12635 Vaigai Exp Chennai Egmore to Madurai Coach S4 Berth 32 dep 06:15 24-12-2026",
        place = "Chennai Egmore", refs = "Pnr:4521367890",
    )

    @Test fun trainGetsTheFullTripKit() {
        val kit = Bundles.kit(train)!!
        assertEquals("Get ready for the trip", kit.name)
        assertEquals(listOf(Step.Calendar, Step.DayPass, Step.LeaveBy, Step.Share), kit.steps)
    }

    @Test fun knotStepsRunFirstAndPayLast() {
        assertEquals(
            listOf(Step.DayPass, Step.LeaveBy, Step.Calendar, Step.Share),
            Bundles.order(listOf(Step.Calendar, Step.DayPass, Step.LeaveBy, Step.Share)),
        )
        assertEquals(listOf(Step.Countdown, Step.Calendar, Step.Pay), Bundles.order(listOf(Step.Pay, Step.Countdown, Step.Calendar)))
    }

    @Test fun familyMessageHasSeatAndPnrButNoSourceText() {
        val msg = Bundles.familyText(train)
        assertTrue(msg, msg.startsWith("Train to Madurai\nThu 24 Dec, 6:15 AM\nChennai Egmore"))
        assertTrue(msg, "Coach S4" in msg && "Berth 32" in msg && "PNR 4521367890" in msg)
        assertFalse(msg, "Vaigai" in msg)
    }

    @Test fun billKitPaysOnlyWithAUpiId() {
        val bill = knot(CardType.Bill, Direction.YouOwe, "EB bill", hasTime = false)
        assertEquals(listOf(Step.Countdown, Step.Calendar), Bundles.kit(bill)!!.steps)
        val upi = bill.copy(refs = "UpiId:tneb@sbi")
        assertEquals(listOf(Step.Countdown, Step.Calendar, Step.Pay), Bundles.kit(upi)!!.steps)
    }

    @Test fun noKitForNotesOrDoneKnots() {
        assertNull(Bundles.kit(knot(CardType.Note)))
        assertNull(Bundles.kit(train.copy(status = Status.Done)))
        assertNull(Bundles.kit(train.copy(dueAt = null)))
    }

    @Test fun leaveByLeadDependsOnHowYouTravel() {
        assertEquals(60, LeaveBy.defaultLead(train))
        assertEquals(180, LeaveBy.defaultLead(knot(CardType.Travel, title = "Flight to Delhi", text = "IndiGo 6E 2134 MAA-DEL boarding 5:30")))
        assertEquals(45, LeaveBy.defaultLead(knot(CardType.Travel, title = "Bus to Coimbatore", text = "redBus ticket, boarding point Koyambedu")))
        assertEquals(ms(day, 5, 15), LeaveBy.at(train, 60, now = ms(day.minusDays(1))))
        assertNull("already past", LeaveBy.at(train, 60, now = ms(day, 5, 30)))
        assertNull("no time, nothing to leave by", LeaveBy.at(train.copy(dueHasTime = false), 60, now = 0))
    }
}
