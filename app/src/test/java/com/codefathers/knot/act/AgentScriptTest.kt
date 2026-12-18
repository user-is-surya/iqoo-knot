package com.codefathers.knot.act

import com.codefathers.knot.act.agent.AgentScript
import com.codefathers.knot.act.agent.Guard
import com.codefathers.knot.act.agent.Scripts
import com.codefathers.knot.act.agent.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentScriptTest {

    @Test fun final_buttons_are_never_pressed() {
        for (b in listOf("Submit request", "SUBMIT", "Pay ₹1,249", "Send", "Confirm", "Delete account", "Place order", "Create account", "Sign up", "Proceed to pay", "I agree"))
            assertTrue(b, Guard.isFinal(b))
        for (b in listOf("Next", "Refund not received", "Continue to details", "Help", "Back", "Order is late"))
            assertFalse(b, Guard.isFinal(b))
    }

    @Test fun a_script_that_taps_submit_is_refused() {
        val bad = AgentScript("x", listOf(Step.Tap("Submit request", "submit"), Step.StopBefore("Done", "")))
        assertNotNull(Guard.check(bad))
        val noHandOver = AgentScript("x", listOf(Step.Tap("Next", "next")))
        assertNotNull(Guard.check(noHandOver))
    }

    @Test fun refund_script_stops_before_submit() {
        val s = Scripts.refundRequest(7, "405-7781234-5563312", "1249", "Fri 18 Dec 2026", "Tue 29 Dec 2026")
        assertNull(Guard.check(s))
        val last = s.steps.last() as Step.StopBefore
        assertEquals("Submit request", last.text)
        val details = s.steps.filterIsInstance<Step.Type>().first { it.label == "Tell us more" }.value
        assertTrue(details.contains("₹1249") && details.contains("405-7781234-5563312") && details.contains("Tue 29 Dec 2026"))
        assertTrue(s.steps.none { it is Step.Tap && Guard.isFinal(it.text) })
    }

    @Test fun signup_script_leaves_the_password_and_the_button() {
        val s = Scripts.signUp(listOf("Full name" to "Test Student", "Email" to "t@example.com"))
        assertNull(Guard.check(s))
        assertEquals(listOf("Full name", "Email"), s.steps.filterIsInstance<Step.Type>().map { it.label })
        assertEquals("Create account", (s.steps.last() as Step.StopBefore).text)
    }
}
