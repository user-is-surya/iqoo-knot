package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.lab.Eval
import com.codefathers.knot.understand.llm.DeviceProfile
import com.codefathers.knot.understand.llm.Proc
import com.codefathers.knot.understand.router.FnCall
import com.codefathers.knot.understand.router.FunctionCalls
import com.codefathers.knot.understand.router.Router
import com.codefathers.knot.understand.router.RouterDecision
import com.codefathers.knot.understand.router.RouterTools
import com.codefathers.knot.understand.tier0.BaseTime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

class RouterTest {

    private val fri18 = BaseTime(LocalDateTime.of(2026, 12, 18, 10, 0), fromMessage = true)

    // ---------- reading FunctionGemma's text ----------

    @Test fun parsesCallsWithEscapedValues() {
        val raw = "<start_function_call>call:save_bill{amount:<escape>₹1,420<escape>,due:<escape>23-12-2026, 5 pm<escape>}<end_function_call>" +
            "<start_function_call>call:pay_with_upi{amount:1420}<end_function_call>"
        val calls = FunctionCalls.parse(raw)
        assertEquals(listOf("save_bill", "pay_with_upi"), calls.map { it.name })
        assertEquals("₹1,420", calls[0].args["amount"])
        assertEquals("23-12-2026, 5 pm", calls[0].args["due"])
        assertEquals("1420", calls[1].args["amount"])
    }

    @Test fun parsesEmptyAndCutOffCalls() {
        assertEquals(listOf(FnCall("nothing_to_save", emptyMap())), FunctionCalls.parse("<start_function_call>call:nothing_to_save{}<end_function_call>"))
        val cut = FunctionCalls.parse("<start_function_call>call:save_refund{amount:<escape>799")
        assertEquals("save_refund", cut.single().name)
        assertEquals("799", cut.single().args["amount"])
        assertTrue(FunctionCalls.parse("I think this is a refund.").isEmpty())
    }

    @Test fun everyDeclaredToolIsKnown() {
        // one tool per line (org.json is only a stub in JVM tests)
        val names = Regex("(?m)^\\{\"name\":\"(\\w+)\"").findAll(RouterTools.TOOLS_JSON).map { it.groupValues[1] }.toSet()
        assertEquals(names, RouterTools.CARDS.keys + RouterTools.NOTHING + RouterTools.ACTIONS.keys)
    }

    // ---------- putting the model together with the rules ----------

    private fun decide(text: String, fromMe: Boolean?, vararg calls: String) = Understand.quick(text, fri18, fromMe).let { d ->
        d to RouterDecision.decide(d.route, calls.map { FnCall(it, emptyMap()) }, d.entities, d.due != null, fromMe, "functiongemma-knot")
    }

    @Test fun sureRulesWinOverTheModel() {
        val (d, r) = decide("Your refund of Rs.1,249 will be credited in 5-7 working days.", null, "save_bill")
        assertTrue(d.route.confident)
        assertEquals(CardType.Refund, r.route.type)
        assertEquals("rules", r.by)
    }

    @Test fun modelFillsInWhenRulesAreUnsure() {
        // no cue word the rules know, but a date: the model's event is backed up
        val (d, r) = decide("Sunday 6 pm, Marina beach, bring the whole gang", false, "save_event", "add_to_calendar")
        assertFalse(d.route.confident)
        assertEquals(CardType.Event, r.route.type)
        assertEquals(Direction.None, r.route.direction)
        assertEquals(listOf("calendar"), r.actions)
        assertEquals("functiongemma-knot", r.by)
        assertEquals(CardType.Event, Router.apply(d, r).type)
    }

    @Test fun modelCardWithoutEvidenceIsDropped() {
        // a bill with no amount anywhere: keep the rules
        val (d, r) = decide("ok see you there", false, "save_bill", "pay_with_upi")
        assertEquals(d.route, r.route)
        assertEquals("rules", r.by)
        assertTrue("no UPI without an amount owed", r.actions.isEmpty())
        assertEquals(d, Router.apply(d, r))
    }

    @Test fun usersOwnTaskStaysTheirs() {
        val (_, r) = decide("Sunday 6 pm project call with the team", true, "save_their_promise")
        assertEquals(Direction.YouOwe, r.route.direction)
    }

    @Test fun actionsNeedWhatTheyAct_on() {
        val (_, r) = decide("Call Ramesh on 98400 12345 about the plumbing", false, "save_contact", "call_number", "join_wifi", "get_directions")
        assertEquals(listOf("call"), r.actions)
    }

    // ---------- iQOO 16 and the M35 ----------

    @Test fun routerPlanPerPhone() {
        val flagship = DeviceProfile.routerFor(DeviceProfile.Tier.FLAGSHIP, hot = false)
        assertEquals(Proc.GPU, flagship.proc)
        assertTrue(flagship.alongsideGemma)
        val mid = DeviceProfile.routerFor(DeviceProfile.Tier.MID, hot = false)
        assertEquals(Proc.CPU, mid.proc)
        assertFalse("the M35's GPU barely fits E2B", mid.alongsideGemma)
        val hot = DeviceProfile.routerFor(DeviceProfile.Tier.FLAGSHIP, hot = true)
        assertEquals(Proc.CPU, hot.proc)
        assertTrue(hot.keepWarmMs < flagship.keepWarmMs)
    }

    // ---------- measuring a router file on the PC (messages.txt only, never the holdout) ----------

    /**
     * Set KNOT_FG_RAW to a TSV of "id<TAB>raw model text" made by the PC harness (see KNOT_STATE,
     * BRANCH router) to compare rules alone with rules + router. Prints, writes nothing, skips if unset.
     */
    @Test fun rulesPlusRouterOnTunedSet() {
        val path = System.getenv("KNOT_FG_RAW") ?: return
        val raw = File(path).readLines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "eval/messages.txt").isFile }
        val cases = Eval.parse(File(root, "eval/messages.txt").readText())
        require(cases.none { it.id.startsWith("x") })
        val rules = cases.associate { it.id to Eval.rules(it) }
        val routed = cases.associate { c ->
            val scam = Scam.check(c.text).isScam
            val calls = FunctionCalls.parse(raw[c.id] ?: "")
            val cards = if (scam) emptyList() else Reading.fallback(c.transcript()).map { d ->
                Eval.card(Router.apply(d, RouterDecision.decide(d.route, calls, d.entities, d.due != null, d.fromMe, "fg")))
            }
            c.id to Eval.Got(c.id, cards, scam)
        }
        println(Eval.render("rules only, messages.txt", Eval.table(cases, rules)))
        println(Eval.render("rules + FunctionGemma router ($path), messages.txt", Eval.table(cases, routed)))
        cases.filter { Eval.mark(it, rules.getValue(it.id)).all != Eval.mark(it, routed.getValue(it.id)).all }.forEach {
            println("changed ${it.id}: rules ${Eval.line(rules.getValue(it.id))} -> router ${Eval.line(routed.getValue(it.id))} calls=${raw[it.id]?.take(120)}")
        }
    }
}
