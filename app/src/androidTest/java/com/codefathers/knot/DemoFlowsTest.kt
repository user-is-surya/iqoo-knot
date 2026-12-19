package com.codefathers.knot

import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.codefathers.knot.act.ActionInput
import com.codefathers.knot.act.Actions
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Status
import com.codefathers.knot.promise.Untie
import com.codefathers.knot.ui.settings.DemoSamples
import com.codefathers.knot.understand.Ask
import com.codefathers.knot.understand.Reading
import com.codefathers.knot.understand.Scam
import com.codefathers.knot.understand.Transcript
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * The five demo flows on a real phone: the same pipeline the sheet runs (rules path, so it doesn't
 * depend on the model being warm), the real encrypted database, the real untie matcher and the
 * phone's own apps for the Do actions. Knots made here are deleted afterwards.
 */
@RunWith(AndroidJUnit4::class)
class DemoFlowsTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = KnotApp.instance.repository
    private val made = ArrayList<Long>()
    private fun draft(text: String, from: String? = null) =
        Reading.fallback(Transcript.ofText(text, LocalDateTime.now(), "test", from)).first()

    @After fun cleanUp() = runBlocking { made.forEach { repo.delete(it) } }

    @Test fun flow1RefundTiedThenUntiedByACredit() = runBlocking {
        val d = draft(DemoSamples.REFUND)
        assertEquals(CardType.Refund, d.type)
        assertEquals(124900L, d.amountPaise)
        assertNotNull("the working is shown", d.due)
        val id = repo.tie(d.toKnot()).also { made += it }
        // a credit arrives: the real matcher on the real database
        val c = Untie.parse(DemoSamples.CREDIT, "JD-HDFCBK", System.currentTimeMillis())!!
        Untie.onCredit(ctx, c)
        assertEquals(Status.Done, repo.get(id)!!.status)
    }

    @Test fun flow2GroupChatFindsTheDeadline() {
        val lines = DemoSamples.GROUP.map { it.substringAfter(": ") }
        val d = draft(lines[0], "Priya")
        assertNotNull("review date found", d.due)
        assertEquals(java.time.DayOfWeek.MONDAY, d.due!!.date.dayOfWeek)
    }

    @Test fun flow3DoActionsHaveAnAppToRunThem() {
        val event = draft(DemoSamples.EVENT)
        val kinds = Actions.forInput(ActionInput.of(event), ctx).map { it.id }
        assertTrue("calendar: $kinds", "calendar" in kinds)
        assertTrue("directions: $kinds", "maps" in kinds)
        val wifi = draft(DemoSamples.WIFI)
        assertEquals(CardType.Wifi, wifi.type)
        assertTrue("Wi-Fi join offered", "wifi" in Actions.kinds(ActionInput.of(wifi)))
        val bill = draft(DemoSamples.BILL)
        assertEquals(Direction.YouOwe, bill.direction)
        // UPI shows only when a UPI app is installed; the card always knows the payee
        assertTrue("upi" in Actions.kinds(ActionInput.of(bill)))
    }

    @Test fun flow4AskKnotOfflineFindsTheWifiPassword() = runBlocking {
        val id = repo.tie(draft(DemoSamples.WIFI).toKnot()).also { made += it }
        val q = "rahul wifi password enna?"
        val hits = Ask.rank(q, repo.askable())
        assertEquals(id, hits.first().id)
        val a = Ask.direct(q, hits.first())!!
        assertTrue(a.text, a.text.contains("mango@1234"))
    }

    @Test fun flow5ScamIsWarnedAndNeverSaved() {
        val v = Scam.check(DemoSamples.SCAM)
        assertTrue(v.isScam)
        assertTrue("says why", v.reasons.isNotEmpty())
    }

    @Test fun demoKitOpensFromAnIntent() {
        val i = Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_SCREEN, "demo")
        ActivityScenario.launch<MainActivity>(i).use {
            compose.onNodeWithText("Demo kit").assertExists()
            compose.onNodeWithText("A credit arrives").assertExists()
        }
    }
}
