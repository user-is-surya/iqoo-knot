package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.DateEngine
import com.codefathers.knot.understand.tier0.DueMention
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.Grounding
import com.codefathers.knot.understand.tier0.Route
import com.codefathers.knot.understand.tier0.RulesRouter
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.ZoneId

/** What Knot understood from one piece of text, before the user ties it. */
data class Draft(
    val text: String,
    val base: BaseTime,
    val fromMe: Boolean?,
    val entities: List<Entity>,
    val route: Route,
    val dates: List<DueMention>,
    val due: DueMention?,
    val type: CardType,
    val direction: Direction,
    val title: String,
    val counterparty: String?,
    val amountPaise: Long?,
    val filledBy: String,
    val sourcePackage: String?,
    val sourceLabel: String?,
    /** Model values that didn't match the text and were dropped. Shown in the Lab. */
    val dropped: List<String> = emptyList(),
    val tier0Millis: Long = 0,
    val modelMillis: Long? = null,
) {
    /** OTPs and Aadhaar numbers are never saved. */
    val blockedReason: String?
        get() = when {
            entities.any { it.kind == Entity.Kind.Otp } -> "This looks like an OTP. Knot never saves OTPs."
            entities.any { it.kind == Entity.Kind.Aadhaar } -> "This has an Aadhaar number. Knot never saves those."
            else -> null
        }

    val refs: List<Entity>
        get() = entities.filter { it.kind in REF_KINDS }

    fun toKnot(now: Long = System.currentTimeMillis()): Knot {
        val zone = ZoneId.systemDefault()
        return Knot(
            type = type,
            direction = direction,
            title = title,
            counterparty = counterparty,
            amountPaise = amountPaise,
            refs = refs.joinToString("\n") { "${it.kind.name}:${it.value}" },
            dueAt = due?.dueAt?.atZone(zone)?.toInstant()?.toEpochMilli(),
            dueHasTime = due?.time != null,
            dueExplanation = due?.explanation,
            duePhrase = due?.phrase,
            baseAt = base.at.atZone(zone).toInstant().toEpochMilli(),
            baseFromMessage = base.fromMessage,
            sourceText = text,
            sourcePackage = sourcePackage,
            sourceLabel = sourceLabel,
            createdAt = now,
            updatedAt = now,
            filledBy = filledBy,
        )
    }

    private companion object {
        val REF_KINDS = setOf(
            Entity.Kind.Pnr, Entity.Kind.UpiRef, Entity.Kind.Ifsc, Entity.Kind.Gstin, Entity.Kind.OrderId,
            Entity.Kind.WifiName, Entity.Kind.WifiPassword, Entity.Kind.Phone, Entity.Kind.Email, Entity.Kind.Url,
        )
    }
}

/** The output of the model, already parsed. Kept free of Android types so it can be tested. */
data class ModelFields(
    val cardType: String?,
    val direction: String?,
    val title: String?,
    val counterparty: String?,
    val model: String,
    val millis: Long,
)

/**
 * The understanding pipeline: tier 0 (dates, IDs, amounts) and the rules first, instantly;
 * then the model, if there is one, for the fields rules are unsure of. Every model value is
 * checked against the source text.
 */
object Understand {

    fun quick(
        text: String,
        base: BaseTime,
        fromMe: Boolean? = null,
        sourcePackage: String? = null,
        sourceLabel: String? = null,
    ): Draft {
        val t0 = System.nanoTime()
        val entities = Extractors.extract(text)
        val dates = DateEngine.findAll(text, base)
        val due = dates.firstOrNull { !it.date.isBefore(base.at.toLocalDate()) }
        val route = RulesRouter.route(text, entities, fromMe)
        val amount = entities.firstOrNull { it.kind == Entity.Kind.Money }?.paise ?: route.bareAmountPaise
        val counterparty = guessCounterparty(text)
        val title = defaultTitle(route.type, route.direction, counterparty, amount, entities, text)
        return Draft(
            text = text, base = base, fromMe = fromMe, entities = entities, route = route, dates = dates, due = due,
            type = route.type, direction = route.direction, title = title, counterparty = counterparty,
            amountPaise = amount, filledBy = "rules", sourcePackage = sourcePackage, sourceLabel = sourceLabel,
            tier0Millis = (System.nanoTime() - t0) / 1_000_000,
        )
    }

    /** The header line the model sees above the message. */
    fun header(d: Draft): String {
        val who = when (d.fromMe) { true -> "by me"; false -> "by someone else"; null -> "sender unknown" }
        val time = "${fmtDay(d.base.at.toLocalDate())} ${d.base.at.year}, ${fmtTime(d.base.at.toLocalTime())}"
        val app = d.sourceLabel?.let { ", in $it" } ?: ""
        return (if (d.base.fromMessage) "Sent $time" else "Selected $time") + ", $who$app:"
    }

    /** Merges model fields into a draft. Rules win where they are sure; model values must ground. */
    fun merge(d: Draft, m: ModelFields): Draft {
        val dropped = ArrayList<String>()
        val modelType = CardType.parse(m.cardType)
        val modelDir = Direction.parse(m.direction)
        val type = if (d.route.confident || modelType == null) d.type else modelType
        val direction = when {
            d.route.confident || modelDir == null -> d.direction
            // a promise the user made is theirs to keep, whatever the model says
            d.fromMe == true && type.promise && modelDir == Direction.OwedToYou -> Direction.YouOwe
            else -> modelDir
        }
        val counterparty = m.counterparty?.let {
            if (Grounding.nameGrounded(it, d.text, d.sourceLabel)) it else { dropped += "counterparty"; null }
        } ?: d.counterparty
        val title = m.title?.takeIf { it.length in 2..60 && !it.contains('{') }
            ?: defaultTitle(type, direction, counterparty, d.amountPaise, d.entities, d.text)
        return d.copy(
            type = type, direction = direction, title = title, counterparty = counterparty,
            filledBy = m.model, dropped = dropped, modelMillis = m.millis,
        )
    }

    // ---------- rules-only fallbacks ----------

    private val FROM = Regex("(?:^|\\n)\\s*(?:from|by|sent by)\\s*:?\\s*([A-Z][\\w&.'-]*(?:\\s+[A-Z][\\w&.'-]*){0,3})")
    private val SIGNED = Regex("(?:-|–|team|regards,?)\\s*([A-Z][\\w&.'-]+(?:\\s+[A-Z][\\w&.'-]+)?)\\s*$")
    private val OWE_NAME_CS = Regex("(?:owe|owes|pay|give)\\s+(?!me\\b|you\\b|u\\b|him\\b|her\\b|them\\b)([A-Z][a-z]+)", RegexOption.IGNORE_CASE)

    fun guessCounterparty(text: String): String? {
        FROM.find(text)?.let { return it.groupValues[1].trim() }
        OWE_NAME_CS.find(text)?.let { m -> val n = m.groupValues[1]; if (n[0].isUpperCase()) return n }
        SIGNED.find(text.trim())?.let { return it.groupValues[1].trim() }
        return null
    }

    fun defaultTitle(
        type: CardType,
        direction: Direction,
        counterparty: String?,
        amountPaise: Long?,
        entities: List<Entity>,
        text: String,
    ): String {
        val who = counterparty?.let { " from $it" } ?: ""
        val order = entities.firstOrNull { it.kind == Entity.Kind.OrderId }?.value
        return when (type) {
            CardType.Refund -> if (order != null) "Refund for order $order" else "Refund$who"
            CardType.Delivery -> if (order != null) "Delivery of order $order" else "Delivery$who"
            CardType.Callback -> "Callback$who"
            CardType.Iou -> when {
                counterparty == null -> if (direction == Direction.YouOwe) "Money to pay back" else "Money to get back"
                direction == Direction.YouOwe -> "Pay back $counterparty"
                else -> "$counterparty pays you back"
            }
            CardType.Bill -> firstWords(text, "Bill")
            CardType.Travel -> entities.firstOrNull { it.kind == Entity.Kind.Pnr }?.let { "Trip, PNR ${it.value}" } ?: "Trip"
            CardType.Wifi -> entities.firstOrNull { it.kind == Entity.Kind.WifiName }?.let { "Wi-Fi ${it.value}" } ?: "Wi-Fi password"
            CardType.Reference -> entities.firstOrNull { it.kind in setOf(Entity.Kind.UpiRef, Entity.Kind.OrderId) }
                ?.let { "${if (it.kind == Entity.Kind.UpiRef) "UPI ref" else "Order"} ${it.value}" } ?: "Reference number"
            else -> firstWords(text, type.label)
        }
    }

    /** The first few words of the first line, as a fallback title. */
    private fun firstWords(text: String, fallback: String): String {
        val line = text.lineSequence().map { it.trim() }.firstOrNull { it.length > 3 } ?: return fallback
        val words = line.split(Regex("\\s+")).take(6).joinToString(" ").trimEnd(',', '.', ':', '!', '-')
        return if (words.length > 48) words.take(47).trimEnd() + "…" else words
    }
}
