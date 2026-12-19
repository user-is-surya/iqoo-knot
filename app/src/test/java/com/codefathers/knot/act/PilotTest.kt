package com.codefathers.knot.act

import com.codefathers.knot.act.agent.Goal
import com.codefathers.knot.act.agent.Move
import com.codefathers.knot.act.agent.Pilot
import com.codefathers.knot.act.agent.UiNode
import com.codefathers.knot.act.fill.Profile
import com.codefathers.knot.act.fill.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PilotTest {
    private val me = Profile(name = "Surya B", email = "surya@example.in", phone = "+91 98765 43210", dob = "01/02/2004")

    private fun btn(id: Int, t: String) = UiNode(id, text = t, clickable = true)
    private fun box(id: Int, hint: String, text: String = "", password: Boolean = false, label: String = "") =
        UiNode(id, text = text, hint = hint, editable = true, password = password, label = label)

    @Test fun landingTapsEmailSignUpNotGoogle() {
        val s = listOf(UiNode(0, text = "Millions of songs. Free on Spotify."), btn(1, "Continue with Google"), btn(2, "Sign up free"), btn(3, "Log in"))
        val m = Pilot.next(s, Goal.SignUp, me)
        assertTrue(m is Move.Tap); assertEquals(2, (m as Move.Tap).id)
    }

    @Test fun signUpWithEmailBeatsGeneric() {
        val s = listOf(btn(0, "Sign up with Google"), btn(1, "Sign up with email"), btn(2, "Sign up free"))
        assertEquals(1, (Pilot.next(s, Goal.SignUp, me) as Move.Tap).id)
    }

    @Test fun fillsEmailFirst() {
        val s = listOf(UiNode(0, text = "What's your email?"), box(1, "Email"), btn(2, "Next"))
        val m = Pilot.next(s, Goal.SignUp, me) as Move.Fill
        assertEquals(Slot.Email, m.slot); assertEquals("surya@example.in", m.value)
    }

    @Test fun nextAfterFilling() {
        val s = listOf(box(1, "Email", text = "surya@example.in"), btn(2, "Next"))
        assertEquals(2, (Pilot.next(s, Goal.SignUp, me) as Move.Tap).id)
    }

    @Test fun passwordIsYourTurn() {
        val s = listOf(UiNode(0, text = "Create a password"), box(1, "Password", password = true), btn(2, "Next"))
        val m = Pilot.next(s, Goal.SignUp, me)
        assertTrue(m is Move.YourTurn); assertEquals(1, (m as Move.YourTurn).id)
    }

    @Test fun otpIsYourTurn() {
        val s = listOf(UiNode(0, text = "Enter the 6-digit code we sent to 98765 43210"), box(1, ""), btn(2, "Verify"))
        assertTrue(Pilot.next(s, Goal.SignUp, me) is Move.YourTurn)
    }

    @Test fun finalButtonIsNeverTapped() {
        val s = listOf(box(1, "Name", text = "Surya B"), box(2, "Email", text = "surya@example.in"), btn(3, "Create account"))
        val m = Pilot.next(s, Goal.SignUp, me)
        assertTrue(m is Move.YourTurn); assertEquals(3, (m as Move.YourTurn).id)
    }

    @Test fun tickedTermsThenPointsAtCreateAccount() {
        val s = listOf(box(1, "Email", text = "surya@example.in"), UiNode(2, text = "I agree to the terms", checkable = true, clickable = true, checked = true), btn(3, "CREATE ACCOUNT"))
        assertEquals(3, (Pilot.next(s, Goal.SignUp, me) as Move.YourTurn).id)
    }

    @Test fun termsTickIsYours() {
        val s = listOf(box(1, "Email", text = "surya@example.in"), UiNode(2, text = "I agree to the Terms", checkable = true, clickable = true), btn(3, "Sign up"))
        assertEquals(2, (Pilot.next(s, Goal.SignUp, me) as Move.YourTurn).id)
    }

    @Test fun phoneGoesInAsTenDigits() {
        val s = listOf(box(1, "Mobile number"))
        assertEquals("9876543210", (Pilot.next(s, Goal.SignUp, me) as Move.Fill).value)
    }

    @Test fun loginFillsOnlyEmailNotName() {
        val s = listOf(box(0, "Name"), box(1, "Email or mobile number"), btn(2, "Continue"))
        assertEquals(1, (Pilot.next(s, Goal.LogIn, me) as Move.Fill).id)
    }

    @Test fun captchaStops() {
        val s = listOf(UiNode(0, text = "Solve this puzzle to protect your account"), btn(1, "Begin"))
        assertTrue(Pilot.next(s, Goal.SignUp, me) is Move.YourTurn)
    }

    @Test fun spotifyWebSignUpFillsEmail() {
        val s = listOf(UiNode(0, text = "Sign up to start listening"), UiNode(1, text = "Email address"),
            UiNode(2, hint = "name@domain.com", viewId = "username", label = "Email address", editable = true, clickable = true),
            btn(3, "Next"), btn(4, "Sign up with phone number"), btn(5, "Sign up with Google"), btn(6, "Sign up with Apple"), btn(7, "Log in"))
        val m = Pilot.next(s, Goal.SignUp, me)
        assertTrue(m.toString(), m is Move.Fill && m.slot == Slot.Email)
        val m2 = Pilot.next(s, Goal.SignUp, me, setOf(Pilot.filledKey(Slot.Email)))
        assertTrue(m2.toString(), m2 is Move.Tap && m2.id == 3)
    }

    @Test fun webBoxWithoutLabelStillFillsEmail() {
        val s = listOf(UiNode(0, text = "Email address"), UiNode(1, hint = "name@domain.com", viewId = "username", editable = true, clickable = true), btn(2, "Next"))
        val m = Pilot.next(s, Goal.SignUp, me)
        assertTrue(m.toString(), m is Move.Fill && m.slot == Slot.Email)
    }

    @Test fun existingAccountSwitchesToLogIn() {
        val s = listOf(UiNode(0, text = "This address is already linked to an existing account. To continue, log in."), btn(1, "Next"), btn(2, "Log in"))
        assertTrue(Pilot.alreadyHasAccount(s)); assertEquals(2, Pilot.logInButton(s)?.id)
    }

    @Test fun spotifyLoginBoxIsEmail() {
        for (lab in listOf("Email", "", "Welcome back")) for (it in listOf(0, 0x21, 0xd1)) {
            val b = UiNode(1, hint = "Error: Please enter your email address.", viewId = "username", label = lab, editable = true, inputType = it)
            assertEquals("label=$lab type=$it", Slot.Email, b.slot)
        }
    }

    @Test fun logInPressesContinueNotSignUp() {
        val s = listOf(UiNode(0, text = "Welcome back"), UiNode(1, text = "imsurya@x.com", label = "Email", viewId = "username", editable = true),
            btn(2, "Continue"), btn(3, "Continue with phone number"), btn(4, "Continue with Google"), UiNode(5, text = "Don't have an account?"), btn(6, "Sign up"))
        val m = Pilot.next(s, Goal.LogIn, me, setOf(Pilot.filledKey(Slot.Email)))
        assertTrue(m.toString(), m is Move.Tap && m.id == 2)
    }

    @Test fun cancelWalksThenPoints() {
        val home = listOf(btn(0, "Home"), btn(1, "Search"), btn(2, "Account"))
        assertEquals(2, (Pilot.next(home, Goal.Cancel, me) as Move.Tap).id)
        val plan = listOf(UiNode(0, text = "Spotify Premium Individual"), btn(1, "Change plan"), btn(2, "Cancel subscription"))
        val m = Pilot.next(plan, Goal.Cancel, me)
        assertTrue(m is Move.YourTurn); assertEquals(2, (m as Move.YourTurn).id); assertTrue(m.last)
    }

    @Test fun stateChangesWhenYouTypeOrTick() {
        val before = listOf(box(1, "Password", password = true), UiNode(2, text = "I agree", checkable = true, clickable = true))
        val typed = listOf(box(1, "Password", text = "•••••", password = true), UiNode(2, text = "I agree", checkable = true, clickable = true))
        val ticked = listOf(box(1, "Password", text = "•••••", password = true), UiNode(2, text = "I agree", checkable = true, clickable = true, checked = true))
        assertEquals(Pilot.signature(before), Pilot.signature(typed))
        assertTrue(Pilot.state(before) != Pilot.state(typed))
        assertTrue(Pilot.state(typed) != Pilot.state(ticked))
    }

    @Test fun noDoubleTypingAndScrollsForMore() {
        val s = listOf(box(1, "Name", text = "Surya B"), box(2, "Email"))
        val tapped = setOf(Pilot.filledKey(Slot.Name), Pilot.filledKey(Slot.Email))
        assertTrue(Pilot.next(s, Goal.SignUp, me, tapped) is Move.Scroll)
        assertNull(Pilot.next(s, Goal.SignUp, me, tapped + Pilot.SCROLL_KEY))
    }

    @Test fun gemmaCantTapBrowserFurniture() {
        val s = listOf(btn(0, "Open the homepage"), btn(1, "Signed in as Surya B. Opens settings."), btn(2, "Account"))
        assertNull(Pilot.parse("{\"tap\": 0}", s, emptySet()))
        assertNull(Pilot.parse("{\"tap\": 1}", s, emptySet()))
        assertEquals(2, (Pilot.parse("{\"tap\": 2}", s, emptySet()) as Move.Tap).id)
    }

    @Test fun cancelBehindLoginIsYourTurn() {
        val s = listOf(UiNode(0, text = "Log in to Spotify"), box(1, "Email or username"), box(2, "Password", password = true), btn(3, "Log In"))
        assertTrue(Pilot.next(s, Goal.Cancel, me) is Move.YourTurn)
    }

    @Test fun cancelOnSpotifyLoginIsYourTurn() {
        val s = listOf(UiNode(0, text = "Welcome back"), box(1, "", label = "Email"), btn(2, "Continue"), btn(3, "Continue with Google"))
        val m = Pilot.next(s, Goal.Cancel, me)
        assertTrue(m is Move.YourTurn && m.leave && !m.last)
    }

    @Test fun cancelWithNoSubscriptionsIsDone() {
        val play = listOf(btn(0, "Navigate up"), UiNode(1, text = "Discover subscriptions"), UiNode(2, text = "You can sign up for subscriptions in your favourite apps"))
        assertTrue(Pilot.next(play, Goal.Cancel, me) is Move.Done)
    }

    @Test fun gemmaCantTapFinalOrSocial() {
        val s = listOf(btn(0, "Continue with Google"), btn(1, "Create account"), btn(2, "Your plan"))
        assertNull(Pilot.parse("{\"tap\": 0}", s, emptySet()))
        assertNull(Pilot.parse("{\"tap\": 1}", s, emptySet()))
        assertNull(Pilot.parse("{\"tap\": 9}", s, emptySet()))
        assertEquals(2, (Pilot.parse("{\"tap\": 2}", s, emptySet()) as Move.Tap).id)
        assertTrue(Pilot.parse("ok {\"your_turn\": \"pay\"}", s, emptySet()) is Move.YourTurn)
    }

    @Test fun describeHidesSecrets() {
        val s = listOf(box(1, "Password", text = "hunter2", password = true))
        assertTrue("hunter2" !in Pilot.describe(s))
    }
}

class PilotCommandTest {
    private fun p(s: String) = com.codefathers.knot.act.agent.PilotCommand.parse(s)

    @Test fun signUp() { val c = p("Knot, sign me up on Spotify as work")!!; assertEquals(Goal.SignUp, c.goal); assertEquals("Spotify", c.service); assertEquals("Work", c.persona) }
    @Test fun logIn() = assertEquals(Goal.LogIn, p("log me into netflix")!!.goal)
    @Test fun cancel() { val c = p("cancel my amazon prime trial")!!; assertEquals(Goal.Cancel, c.goal); assertEquals("Amazon", c.service) }
    @Test fun noServiceIsNotACommand() = assertNull(p("remind me to sign up for the hackathon tomorrow"))
    @Test fun ordinaryNote() = assertNull(p("I owe Arjun 300 for the Spotify family plan"))
}

class TrialsTest {
    @Test fun trialKnotDueAndTotals() {
        val now = 1_766_000_000_000L
        val k = com.codefathers.knot.promise.Trials.trialKnot("Spotify", "com.spotify.music", 30, 11_900, "Personal", now)
        assertEquals(now + 30 * 86_400_000L, k.dueAt)
        assertEquals(com.codefathers.knot.knots.CardType.Renewal, k.type)
        val done = k.copy(id = 2, status = com.codefathers.knot.knots.Status.Done, untieNote = com.codefathers.knot.promise.Trials.CANCELLED)
        val t = com.codefathers.knot.promise.Trials.totals(listOf(k.copy(id = 1), done))
        assertEquals(1, t.open.size); assertEquals(11_900L, t.monthlyPaise); assertEquals(11_900L, t.savedPaise)
    }
}
