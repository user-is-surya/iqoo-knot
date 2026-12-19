package com.codefathers.knot.understand.router

import android.content.Context
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Understand

/**
 * Tier 1 routing for one message. The rules answer at once; FunctionGemma is asked only when
 * the rules aren't sure (saves battery: no model run for a clear "refund of Rs 1,249"), and its
 * answer is used only when tier 0 backs it up. With no router model on the phone this is the
 * rules, unchanged.
 */
object Router {

    suspend fun route(context: Context, d: Draft, sender: String? = d.speaker): Routed {
        val rules = d.route
        if (rules.confident) return Routed(rules, emptyList(), "rules")
        val (model, calls) = FunctionGemmaRouter.calls(context, d.text, d.fromMe, sender) ?: return Routed(rules, emptyList(), "rules")
        return RouterDecision.decide(rules, calls, d.entities, hasDate = d.due != null, fromMe = d.fromMe, model = model)
    }

    /** A router model is on this phone (the fine-tune, or the base file when asked for). Off means callers skip it entirely. */
    fun isOn(context: Context): Boolean = FunctionGemmaRouter.modelFile(context.applicationContext) != null

    /**
     * Second look at the rules' drafts for one selection or shared text: only the drafts the
     * rules weren't sure about go to the router. Returns old draft -> new draft for the ones it
     * changed, so a caller can swap them in only if they are still on screen.
     */
    suspend fun refine(context: Context, drafts: List<Draft>): Map<Draft, Draft> {
        if (!isOn(context)) return emptyMap()
        val out = LinkedHashMap<Draft, Draft>()
        for (d in drafts) {
            if (!needsLook(d)) continue
            val new = apply(d, route(context, d))
            if (new !== d) out[d] = new
        }
        return out
    }

    /** Worth a model run: the rules weren't sure, and it isn't something Knot never saves (an OTP). */
    fun needsLook(d: Draft): Boolean = !d.route.confident && d.blockedReason == null

    /** The draft with the router's card, when it changed anything. */
    fun apply(d: Draft, r: Routed): Draft {
        if (r.route === d.route || (r.route.type == d.type && r.route.direction == d.direction)) return d
        val title = Understand.defaultTitle(r.route.type, r.route.direction, d.counterparty, d.amountPaise, d.entities, d.text)
        return d.copy(route = r.route, type = r.route.type, direction = r.route.direction, title = title, filledBy = r.by)
    }
}
