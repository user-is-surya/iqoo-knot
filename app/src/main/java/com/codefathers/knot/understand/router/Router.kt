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

    /** The draft with the router's card, when it changed anything. */
    fun apply(d: Draft, r: Routed): Draft {
        if (r.route === d.route || (r.route.type == d.type && r.route.direction == d.direction)) return d
        val title = Understand.defaultTitle(r.route.type, r.route.direction, d.counterparty, d.amountPaise, d.entities, d.text)
        return d.copy(route = r.route, type = r.route.type, direction = r.route.direction, title = title, filledBy = r.by)
    }
}
