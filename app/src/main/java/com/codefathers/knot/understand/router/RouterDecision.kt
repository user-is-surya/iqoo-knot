package com.codefathers.knot.understand.router

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Route

/** The router's answer: the card route, the Do actions worth showing first, and who decided. */
data class Routed(
    val route: Route,
    /** Action ids from act/Actions.kt ("calendar", "upi", "maps", "wifi", "call", "nudge"), best first. */
    val actions: List<String>,
    /** "rules" or the router model's name. */
    val by: String,
    /** The raw calls, for the Lab screen and the logs. */
    val calls: List<FnCall> = emptyList(),
)

/**
 * Puts FunctionGemma's calls together with the rules. The rules stay in charge when they are
 * sure; the small model only fills in when they aren't, and only with a card the tier-0
 * findings back up (a bill needs an amount, Wi-Fi needs a network, and so on). Every action it
 * asks for must have what it needs in the text. Anything else falls back to the rules.
 */
object RouterDecision {

    fun decide(
        rules: Route,
        calls: List<FnCall>,
        entities: List<Entity>,
        hasDate: Boolean,
        fromMe: Boolean?,
        model: String,
    ): Routed {
        val kinds = entities.map { it.kind }.toSet()
        val hasMoney = Entity.Kind.Money in kinds || rules.bareAmountPaise != null
        val card = calls.firstOrNull { it.name in RouterTools.CARDS }?.let { RouterTools.CARDS.getValue(it.name) }

        val route = when {
            rules.confident -> rules
            card == null -> rules
            !backed(card.type, kinds, hasMoney, hasDate, rules) -> rules
            else -> {
                var dir = card.direction
                // the user's own message: a task in it is theirs to keep, not someone else's promise
                if (card.type == CardType.Task && fromMe == true) dir = Direction.YouOwe
                if (card.type == CardType.Task && fromMe == false && rules.type == CardType.Task) dir = rules.direction
                Route(card.type, dir, confident = false, reason = "FunctionGemma: ${calls.first { it.name in RouterTools.CARDS }.name}", bareAmountPaise = rules.bareAmountPaise)
            }
        }
        val actions = calls.mapNotNull { RouterTools.ACTIONS[it.name] }.distinct()
            .filter { actionBacked(it, route, kinds, hasMoney, hasDate) }
        val by = if (route === rules) "rules" else model
        return Routed(route, actions, by, calls)
    }

    /** Is there anything in the text that supports this kind of card? */
    fun backed(type: CardType, kinds: Set<Entity.Kind>, hasMoney: Boolean, hasDate: Boolean, rules: Route): Boolean = when (type) {
        CardType.Refund, CardType.Bill, CardType.Iou -> hasMoney
        CardType.Renewal -> hasDate || hasMoney
        CardType.Travel -> Entity.Kind.Pnr in kinds || rules.type == CardType.Travel
        CardType.Wifi -> Entity.Kind.WifiName in kinds || Entity.Kind.WifiPassword in kinds
        CardType.Reference -> kinds.any { it in REF_KINDS }
        CardType.Contact -> Entity.Kind.Phone in kinds || Entity.Kind.Email in kinds
        CardType.Place -> rules.type == CardType.Place
        CardType.Event, CardType.Delivery, CardType.Callback, CardType.Task -> hasDate || rules.type == type
        CardType.Poll -> rules.type == CardType.Poll
        CardType.Document, CardType.Warranty, CardType.List, CardType.Note -> true
    }

    private fun actionBacked(id: String, route: Route, kinds: Set<Entity.Kind>, hasMoney: Boolean, hasDate: Boolean): Boolean = when (id) {
        "calendar" -> hasDate
        "upi" -> hasMoney && route.direction == Direction.YouOwe && route.type in setOf(CardType.Bill, CardType.Iou)
        "maps" -> route.type in setOf(CardType.Place, CardType.Event, CardType.Delivery)
        "wifi" -> Entity.Kind.WifiName in kinds
        "call" -> Entity.Kind.Phone in kinds
        "nudge" -> route.direction == Direction.OwedToYou && route.type in setOf(CardType.Iou, CardType.Task, CardType.Callback)
        else -> false
    }

    private val REF_KINDS = setOf(Entity.Kind.UpiRef, Entity.Kind.OrderId, Entity.Kind.Ifsc, Entity.Kind.Gstin)
}
