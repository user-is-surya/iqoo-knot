package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.promise.Untie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UntieTest {
    private val day = 24 * 3_600_000L
    private val now = 1_800_000_000_000L
    private fun k(id: Long, type: CardType, paise: Long, who: String? = null, created: Long = now - 3 * day, due: Long? = null) = Knot(
        id = id, type = type, direction = Direction.OwedToYou, title = "t$id", counterparty = who, amountPaise = paise, dueAt = due,
        baseAt = 0, baseFromMessage = false, sourceText = "x", createdAt = created, updatedAt = created,
    )

    @Test fun bankRefundSms() {
        val c = Untie.parse("Rs.1,249.00 credited to A/c XX4821 on 20-12-26 by refund from QUICKBITE. UPI Ref 412345678901. -HDFC Bank", "AX-HDFCBK", now)!!
        assertEquals(124900L, c.paise)
        assertEquals("412345678901", c.upiRef)
        assertEquals(1L, Untie.match(c, listOf(k(1, CardType.Refund, 124900), k(2, CardType.Iou, 30000)))!!.id)
    }

    @Test fun upiFromAFriend() {
        val c = Untie.parse("You have received Rs 300.00 from ARJUN KUMAR (arjun@okaxis) via UPI. Ref no 512345678901", "VM-PAYTMB", now)!!
        val pick = Untie.match(c, listOf(k(1, CardType.Iou, 30000, "Priya"), k(2, CardType.Iou, 30000, "Arjun")))!!
        assertEquals(2L, pick.id)
    }

    @Test fun debitsAndOtpsAreIgnored() {
        assertNull(Untie.parse("Rs 1249 debited from A/c XX4821 and credited to QUICKBITE", "AX-HDFCBK", now))
        assertNull(Untie.parse("482913 is the OTP to receive Rs 500. Do not share.", "AX-ICICIB", now))
    }

    @Test fun wrongAmountOrTooOldDoesNotUntie() {
        val c = Untie.parse("INR 500.00 credited to your account", "AX-SBIINB", now)!!
        assertNull(Untie.match(c, listOf(k(1, CardType.Refund, 124900))))
        assertNull(Untie.match(c, listOf(k(1, CardType.Refund, 50000, created = now - 90 * day))))
        assertNull(Untie.match(c, listOf(k(1, CardType.Refund, 50000, created = now + day))))
    }
}
