package com.codefathers.knot.act.appfunctions

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.understand.Reading
import com.codefathers.knot.understand.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class KnotCallsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val nowAt = LocalDateTime.of(2026, 12, 19, 10, 0)
    private val now = nowAt.atZone(zone).toInstant().toEpochMilli()
    private fun at(d: LocalDateTime) = d.atZone(zone).toInstant().toEpochMilli()

    private fun knot(
        id: Long, title: String, due: LocalDateTime?, type: CardType = CardType.Task, dir: Direction = Direction.YouOwe,
        hasTime: Boolean = false, snoozed: Long? = null, sensitive: Boolean = false, amount: Long? = null, refs: String = "",
        who: String? = null, status: Status = Status.Open,
    ) = Knot(
        id = id, type = type, direction = dir, title = title, counterparty = who, amountPaise = amount, refs = refs,
        dueAt = due?.let(::at), dueHasTime = hasTime, baseAt = 0, baseFromMessage = false, sourceText = title,
        createdAt = 0, updatedAt = 0, snoozedUntil = snoozed, sensitive = sensitive, status = status,
        dueExplanation = due?.let { "5-7 working days, later end" },
    )

    // ---- what is never read ----

    @Test fun emptyAndHugeTextAreRefused() {
        assertTrue(KnotCalls.gate("   ") is KnotCalls.Gate.Refuse)
        assertTrue(KnotCalls.gate("a".repeat(KnotCalls.MAX_CHARS + 1)) is KnotCalls.Gate.Refuse)
    }

    @Test fun otpsAreNeverSaved() {
        val g = KnotCalls.gate("482913 is your OTP to log in. Do not share it with anyone.")
        assertTrue(g is KnotCalls.Gate.Refuse && "OTP" in g.why)
    }

    @Test fun scamsComeBackWithReasons() {
        val g = KnotCalls.gate("Dear customer your KYC has expired and your account will be blocked today. Update now: http://bit.ly/kyc-upd8")
        assertTrue(g is KnotCalls.Gate.ScamText && g.reasons.isNotEmpty())
    }

    @Test fun aRealRefundGoesAhead() {
        assertEquals(KnotCalls.Gate.Go, KnotCalls.gate("Your refund of Rs 1,249 for order 4471 will be credited in 5-7 working days."))
    }

    // ---- same pipeline as the sheet ----

    @Test fun aRefundTextBecomesOneRefundKnot() {
        val t = Transcript.ofText("Your refund of Rs 1,249 for order 4471 will be credited in 5-7 working days.", nowAt, "Assistant")
        val drafts = Reading.fallback(t)
        assertNull(KnotCalls.nothingToSave(drafts))
        val save = KnotCalls.toSave(drafts)
        assertEquals(1, save.size)
        assertEquals(CardType.Refund, save[0].type)
        assertEquals(Direction.OwedToYou, save[0].direction)
        assertEquals(124_900L, save[0].amountPaise)
        assertTrue(save[0].due != null)
    }

    @Test fun whoWroteItDecidesTheDirection() {
        val arjun = Reading.fallback(Transcript.ofText("I owe you 300, will give it on Sunday", nowAt, "Assistant", "Arjun"))
        assertEquals(Direction.OwedToYou, KnotCalls.toSave(arjun).single().direction)
        val me = Reading.fallback(Transcript.ofText("I owe you 300, will give it on Sunday", nowAt, "Assistant", "me"))
        assertEquals(Direction.YouOwe, KnotCalls.toSave(me).single().direction)
    }

    @Test fun nothingFoundSaysSo() {
        assertEquals("Knot found nothing to remember in this text.", KnotCalls.nothingToSave(emptyList()))
    }

    // ---- what's due ----

    @Test fun dueSoonKeepsTheWindowLatePromisesAndHidesSnoozed() {
        val list = listOf(
            knot(1, "Send report", nowAt.plusDays(2)),
            knot(2, "Bill next month", nowAt.plusDays(40)),
            knot(3, "Refund late", nowAt.minusDays(3), CardType.Refund, Direction.OwedToYou),
            knot(4, "Concert last week", nowAt.minusDays(5), CardType.Event, Direction.None),
            knot(5, "Snoozed task", nowAt.plusDays(1), snoozed = now + 3_600_000),
            knot(6, "Today 6 pm", nowAt.withHour(18), hasTime = true),
            knot(7, "Done one", nowAt.plusDays(1), status = Status.Done),
        )
        val due = KnotCalls.dueSoon(list, now, 7, zone)
        assertEquals(listOf(3L, 6L, 1L), due.map { it.id })
        assertTrue(KnotCalls.isLate(due[0], now, zone))
        assertEquals("2 things due by Sat 26 Dec, 1 late.", KnotCalls.dueSummary(due, now, 7, zone))
    }

    @Test fun zeroDaysIsTodayOnly() {
        val list = listOf(knot(1, "Today", nowAt.withHour(20), hasTime = true), knot(2, "Tomorrow", nowAt.plusDays(1)))
        assertEquals(listOf(1L), KnotCalls.dueSoon(list, now, 0, zone).map { it.id })
    }

    @Test fun aSnoozeThatEndedShowsAgain() {
        val list = listOf(knot(1, "Back again", nowAt.plusDays(1), snoozed = now - 1))
        assertEquals(1, KnotCalls.dueSoon(list, now, 7, zone).size)
    }

    // ---- what an assistant sees ----

    @Test fun infoSaysWhichWayAndHowMuch() {
        val i = KnotCalls.info(knot(9, "Arjun pays you back ₹300", nowAt.plusDays(1), CardType.Iou, Direction.OwedToYou, amount = 30_000, who = "Arjun"), now, zone)
        assertEquals("owed_to_you", i.direction)
        assertEquals("Money owed", i.kind)
        assertTrue(i.amount!!.contains("300"))
        assertEquals("Arjun", i.counterparty)
        assertEquals("2026-12-20T10:00", i.dueAt)
        assertFalse(i.late)
        assertFalse(i.isPrivate)
    }

    @Test fun privateKnotsShowOnlyThatTheyExist() {
        val k = knot(3, "Rahul home wifi", null, CardType.Wifi, Direction.None, sensitive = true, amount = 500, who = "Rahul",
            refs = "WifiName:Rahul_Home\nWifiPassword:sunflower@42")
        val i = KnotCalls.info(k, now, zone)
        assertEquals(KnotCalls.PRIVATE_TITLE, i.title)
        assertNull(i.counterparty)
        assertNull(i.amount)
        assertNull(i.dueWorking)
        assertTrue(i.isPrivate)
    }

    @Test fun searchAnswersFromAnOpenCard() {
        val wifi = knot(3, "Rahul home wifi", null, CardType.Wifi, Direction.None, refs = "WifiName:Rahul_Home\nWifiPassword:sunflower@42")
        val (answer, list) = KnotCalls.answer("rahul wifi password", emptyList(), listOf(wifi), LocalDate.of(2026, 12, 19))
        assertTrue(answer!!.contains("sunflower@42"))
        assertEquals(3L, list.first().id)
    }

    @Test fun searchNeverReadsOutAPrivateCard() {
        val wifi = knot(3, "Rahul home wifi", null, CardType.Wifi, Direction.None, sensitive = true, refs = "WifiName:Rahul_Home\nWifiPassword:sunflower@42")
        val (answer, _) = KnotCalls.answer("rahul wifi password", emptyList(), listOf(wifi), LocalDate.of(2026, 12, 19))
        assertFalse(answer!!.contains("sunflower"))
        assertTrue(answer.contains("private"))
    }

    @Test fun moneyQuestionsAreWorkedOutFromTheLedger() {
        val open = listOf(
            knot(1, "Arjun pays you back", null, CardType.Iou, Direction.OwedToYou, amount = 30_000),
            knot(2, "Refund", null, CardType.Refund, Direction.OwedToYou, amount = 124_900),
            knot(3, "EB bill", null, CardType.Bill, Direction.YouOwe, amount = 99_900),
        )
        val (answer, list) = KnotCalls.answer("how much do people owe me", open, emptyList(), LocalDate.of(2026, 12, 19))
        assertTrue(answer!!.contains("1,549"))
        assertEquals(setOf(1L, 2L), list.map { it.id }.toSet())
    }

    @Test fun dueAnswersHidePrivateTitles() {
        val open = listOf(knot(1, "Secret thing", LocalDateTime.of(2026, 12, 19, 18, 0), hasTime = true, sensitive = true))
        val (answer, list) = KnotCalls.answer("what's due today", open, emptyList(), LocalDate.of(2026, 12, 19))
        assertFalse(answer!!.contains("Secret"))
        assertEquals(1L, list.single().id)
        assertTrue(list.single().sensitive)
    }
}
