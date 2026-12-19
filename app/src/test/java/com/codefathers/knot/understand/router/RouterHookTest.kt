package com.codefathers.knot.understand.router

import com.codefathers.knot.understand.Understand
import com.codefathers.knot.understand.tier0.BaseTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** What the capture sheet hands the router, and what it keeps when the router has nothing to add. */
class RouterHookTest {
    private val now = LocalDateTime.of(2026, 12, 19, 10, 0)
    private fun quick(t: String, fromMe: Boolean? = null) = Understand.quick(t, BaseTime(now, false), fromMe)

    @Test fun confidentRulesCardsNeverGoToTheModel() {
        assertFalse(Router.needsLook(quick("Your refund of Rs 1,249 will be credited in 5-7 working days")))
        assertFalse(Router.needsLook(quick("I owe Arjun 300", fromMe = true)))
    }

    @Test fun unsureCardsDo() {
        assertTrue(Router.needsLook(quick("hmm ok see you there then")))
    }

    @Test fun otpsNeverGoToTheModel() {
        assertFalse(Router.needsLook(quick("123456 is your OTP for login. Do not share it with anyone.")))
    }

    @Test fun nothingChangedKeepsTheSameDraft() {
        val d = quick("hmm ok see you there then")
        assertSame(d, Router.apply(d, Routed(d.route, emptyList(), "rules")))
    }
}
