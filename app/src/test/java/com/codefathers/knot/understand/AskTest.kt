package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class AskTest {
    private val today = LocalDate.of(2026, 12, 17) // Thu
    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun k(id: Long, type: CardType, dir: Direction, title: String, who: String? = null, paise: Long? = null,
                  due: LocalDateTime? = null, refs: String = "", text: String = title) = Knot(
        id = id, type = type, direction = dir, title = title, counterparty = who, amountPaise = paise, dueAt = due?.let(::ms),
        dueHasTime = due != null, refs = refs, baseAt = 0, baseFromMessage = false, sourceText = text, createdAt = 0, updatedAt = 0,
    )

    private val wifi = k(1, CardType.Wifi, Direction.None, "Rahul's Wi-Fi", "Rahul", refs = "WifiName:Rahul_5G\nWifiPassword:mango@123", text = "rahul wifi Rahul_5G pass mango@123")
    private val arjun = k(2, CardType.Iou, Direction.OwedToYou, "Arjun returns ₹300", "Arjun", 30000, today.plusDays(3).atTime(18, 0))
    private val refund = k(3, CardType.Refund, Direction.OwedToYou, "Refund for order QB-58213", "QuickBite", 124900, today.plusDays(5).atTime(23, 59))
    private val bill = k(4, CardType.Bill, Direction.YouOwe, "EB bill", null, 124000, today.plusDays(1).atTime(23, 59))
    private val gas = k(5, CardType.Delivery, Direction.OwedToYou, "Gas cylinder delivery", "Indane", null, today.plusDays(2).atTime(12, 0), text = "gas booking delivered by Saturday noon")
    private val all = listOf(wifi, arjun, refund, bill, gas)

    @Test fun wifiPasswordTanglish() {
        val q = "rahul wifi password enna?"
        assertEquals(Ask.Kind.Search, Ask.kind(q))
        val hits = Ask.rank(q, all)
        assertEquals(1L, hits.first().id)
        val a = Ask.direct(q, hits.first())!!
        assertTrue(a.text, a.text.contains("mango@123") && a.text.contains("Rahul_5G"))
    }

    @Test fun owedToMeIsExact() {
        val a = Ask.exact("how much do people owe me?", all, today)!!
        assertTrue(a.text, a.text.contains("₹1,549"))
        assertEquals(3, a.sources.size)
    }

    @Test fun dueThisWeekAndTomorrow() {
        val week = Ask.exact("what's due this week?", all, today)!!
        assertEquals(listOf(4L, 5L, 2L), week.sources.map { it.id }) // Fri, Sat, Sun; the refund falls next week
        val tmrw = Ask.exact("naalaiku enna due?", all, today)!!
        assertEquals(listOf(4L), tmrw.sources.map { it.id })
    }

    @Test fun whenQuestionAnsweredFromTheCard() {
        val q = "gas booking eppo varum?"
        val top = Ask.rank(q, all).first()
        assertEquals(5L, top.id)
        assertTrue(Ask.direct(q, top)!!.text.startsWith("Gas cylinder delivery: Sat 19 Dec"))
    }

    @Test fun iOweInHindi() {
        assertEquals(Ask.Kind.IOwe, Ask.kind("mujhe kitna dena hai?"))
        assertTrue(Ask.exact("what do I owe?", all, today)!!.text.contains("₹1,240"))
    }
}
