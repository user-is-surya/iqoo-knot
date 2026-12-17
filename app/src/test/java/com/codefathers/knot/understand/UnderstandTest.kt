package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.llm.JsonCut
import com.codefathers.knot.understand.tier0.BaseTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class UnderstandTest {

    private val fri11 = BaseTime(LocalDateTime.of(2026, 12, 11, 10, 34), fromMessage = true)
    private val refund = "Sorry about that! Your refund of ₹1,249 for order #QB-58213 will be credited to your original payment method in 5-7 working days."

    @Test fun refundCardFromRulesAlone() {
        val d = Understand.quick(refund, fri11, fromMe = false)
        assertEquals(CardType.Refund, d.type)
        assertEquals(Direction.OwedToYou, d.direction)
        assertEquals(124900L, d.amountPaise)
        assertEquals(LocalDate.of(2026, 12, 22), d.due!!.date)
        assertEquals("Refund for order QB-58213", d.title)
        assertEquals("OrderId:QB-58213", d.toKnot().refs)
        assertNull(d.blockedReason)
        assertTrue("tier 0 took ${d.tier0Millis} ms", d.tier0Millis < 100)
    }

    @Test fun modelFillsNameButMustGround() {
        val d = Understand.quick("From QuickBite Support:\n$refund", fri11, fromMe = false)
        val good = Understand.merge(d, ModelFields("refund", "owed_to_you", "QuickBite refund", "QuickBite Support", "test", 1))
        assertEquals("QuickBite Support", good.counterparty)
        assertEquals("QuickBite refund", good.title)
        val bad = Understand.merge(Understand.quick(refund, fri11), ModelFields("refund", "owed_to_you", "Refund", "Swiggy", "test", 1))
        assertNull(bad.counterparty)
        assertEquals(listOf("counterparty"), bad.dropped)
    }

    @Test fun confidentRulesBeatTheModel() {
        val d = Understand.quick(refund, fri11, fromMe = false)
        val m = Understand.merge(d, ModelFields("note", "none", "Something", null, "test", 1))
        assertEquals(CardType.Refund, m.type)
        assertEquals(Direction.OwedToYou, m.direction)
    }

    @Test fun myPromiseStaysMine() {
        val d = Understand.quick("will send it tomorrow", fri11, fromMe = true)
        val m = Understand.merge(d, ModelFields("task", "owed_to_you", "Send it", null, "test", 1))
        assertEquals(Direction.YouOwe, m.direction)
    }

    @Test fun otpIsBlocked() {
        assertNotNull(Understand.quick("482913 is your OTP for login", fri11).blockedReason)
    }

    @Test fun iouCounterparty() {
        val d = Understand.quick("I owe Arjun 300, will return Sunday", fri11, fromMe = true)
        assertEquals(CardType.Iou, d.type)
        assertEquals("Arjun", d.counterparty)
        assertEquals("Pay back Arjun", d.title)
        assertEquals(30000L, d.amountPaise)
        assertEquals(LocalDate.of(2026, 12, 13), d.due!!.date)
    }

    @Test fun headerForTheModel() {
        val d = Understand.quick("hi", fri11, fromMe = true, sourceLabel = "WhatsApp")
        assertEquals("Sent Fri 11 Dec 2026, 10:34 AM, by me, in WhatsApp:", Understand.header(d))
    }

    @Test fun jsonCutSkipsJunk() {
        val raw = "{\"{\"card_type\":\"refund\",\"direction\":\"owed_to_you\",\"title\":\"a {b}\",\"counterparty\":null}\n```"
        assertEquals("{\"card_type\":\"refund\",\"direction\":\"owed_to_you\",\"title\":\"a {b}\",\"counterparty\":null}", JsonCut.candidates(raw, "card_type").first())
        assertTrue(JsonCut.candidates("no json here", "card_type").none())
    }
}
