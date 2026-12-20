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
    val place: String? = null,
    /** "me", a name, or null. */
    val speaker: String? = null,
    val chatTitle: String? = null,
    /** Which message of the transcript this came from. */
    val sourceIndex: Int = 0,
    /** An open knot this message changes or settles. */
    val updatesKnotId: Long? = null,
    /** A warning about the date, shown on the card. */
    val dateNote: String? = null,
    /** The whole message, when [text] is only the part this knot is about. */
    val fullText: String? = null,
    /** How many messages on screen were about this same thing (reminders, repeats). */
    val mentions: Int = 1,
    /** It's already in the ledger and this adds nothing new. */
    val alreadyTied: Boolean = false,
    /** A plan that changed: the old place or time this replaces ("LH1", "Mon 21 Dec, 10 AM"). */
    val replaces: String? = null,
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
            sourceText = fullText ?: text,
            sourcePackage = sourcePackage,
            // "from Knot" or "from Shell" tells the user nothing: keep the app only when it's a real one
            sourceLabel = Understand.realSource(sourcePackage, sourceLabel),
            place = place,
            speaker = speaker,
            chatTitle = chatTitle,
            createdAt = now,
            updatedAt = now,
            filledBy = filledBy,
        )
    }

    private companion object {
        val REF_KINDS = setOf(
            Entity.Kind.Pnr, Entity.Kind.UpiRef, Entity.Kind.UpiId, Entity.Kind.Ifsc, Entity.Kind.Gstin, Entity.Kind.OrderId,
            Entity.Kind.WifiName, Entity.Kind.WifiPassword, Entity.Kind.Phone, Entity.Kind.Email, Entity.Kind.Url,
        )
    }
}

/**
 * Tier 0 (dates, IDs, amounts) and the rules, instant and offline. Gemma reads on top of
 * this (see [Reading]); this is also the fallback when there is no model.
 */
object Understand {
    private val PROMISED = Regex("(?i)\\b(will|shall|by|within|expected|before)\\b")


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
        val route = RulesRouter.route(text, entities, fromMe)
        // "will be credited by 15 Dec", read on 19 Dec: a promise that is already late, so keep its date
        // (the card shows it late and the follow-up ladder starts); past dates in other texts are history
        val due = dates.firstOrNull { !it.date.isBefore(base.at.toLocalDate()) }
            ?: dates.lastOrNull()?.takeIf { route.direction == Direction.OwedToYou && route.type.promise && PROMISED.containsMatchIn(text) }
        val amount = entities.firstOrNull { it.kind == Entity.Kind.Money }?.paise ?: route.bareAmountPaise
        val counterparty = guessCounterparty(text)
        val title = defaultTitle(route.type, route.direction, counterparty, amount, entities, text)
        return Draft(
            text = text, base = base, fromMe = fromMe, entities = entities, route = route, dates = dates, due = due,
            type = route.type, direction = route.direction, title = title, counterparty = counterparty,
            amountPaise = amount, filledBy = "rules", sourcePackage = sourcePackage, sourceLabel = sourceLabel,
            tier0Millis = (System.nanoTime() - t0) / 1_000_000,
            place = placeOf(text, route.type),
        )
    }

    // ---------- rules-only fallbacks ----------

    private val FROM = Regex("(?:^|\\n)\\s*(?:from|by|sent by)\\s*:?\\s*([A-Z][\\w&.'-]*(?:\\s+[A-Z][\\w&.'-]*){0,3})")
    private val SIGNED = Regex("(?:-|–|team|regards,?)\\s*([A-Z][\\w&.'-]+(?:\\s+[A-Z][\\w&.'-]+)?)\\s*$")
    private val OWE_NAME_CS = Regex("(?:owe|owes|pay|give)\\s+(?!me\\b|you\\b|u\\b|him\\b|her\\b|them\\b)([A-Z][a-z]+)", RegexOption.IGNORE_CASE)

    // "at BIEC, Tumkur Road, Bengaluru", "venue: Cubbon Park": a capitalised name after at/venue,
    // up to the end of the sentence. "at 6 PM" starts with a digit, so it never matches.
    private val PLACE_AT = Regex("(?:\\bat|\\bvenue\\s*(?:is|:|-)?|@)\\s+((?:[A-Z][\\p{L}'&.-]*|[0-9]+[A-Za-z]*)(?:[ ,]+(?:[A-Z0-9][\\p{L}0-9'&.-]*|of|the|near|opp\\.?)){0,7})")

    /** Where an event is, for Directions when the model isn't there to say. */
    fun placeOf(text: String, type: CardType): String? {
        if (type != CardType.Event && type != CardType.Place) return null
        return PLACE_AT.findAll(text).map { it.groupValues[1].substringBefore(". ").trim().trimEnd('.', ',', '-') }
            .firstOrNull { p -> p.length >= 3 && p.first().isLetter() && p.split(Regex("[ ,]+")).size <= 8 }
    }

    private const val SELF_PACKAGE = "com.codefathers.knot"
    private val NOT_AN_APP = setOf("knot", "shell", "android system", "system ui", "android")

    /** The app a text came from, or null when that is Knot itself, adb's shell or the system. */
    fun realSource(pkg: String?, label: String?): String? {
        if (pkg != null && (pkg == SELF_PACKAGE || pkg == "com.android.shell" || pkg == "android")) return null
        val l = label?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return l.takeUnless { it.lowercase() in NOT_AN_APP }
    }

    // shops and services people get refunds, deliveries and bills from, named in the text itself
    private val KNOWN_PARTIES = listOf(
        "Flipkart", "Amazon", "Myntra", "Meesho", "Ajio", "Nykaa", "Swiggy", "Zomato", "Zepto", "Blinkit", "BigBasket",
        "Dunzo", "Paytm", "PhonePe", "Google Pay", "GPay", "IRCTC", "MakeMyTrip", "redBus", "Uber", "Ola", "Rapido",
        "Airtel", "Jio", "BSNL", "Tata Play", "Tata Cliq", "Croma", "Reliance Digital", "JioMart", "Lenskart", "Decathlon",
        "IKEA", "BookMyShow", "Netflix", "Spotify", "Hotstar", "Bescom", "Tangedco",
    )
    private val KNOWN_PARTY_CASE = KNOWN_PARTIES.associateBy { it.lowercase() }
    private val KNOWN_PARTY = Regex("\\b(" + KNOWN_PARTIES.joinToString("|") { Regex.escape(it) } + ")\\b", RegexOption.IGNORE_CASE)
    // "Flipkart: your refund...", "HDFC Bank: Rs 500 credited": a name heading the first line
    private val HEADER = Regex("^\\s*([A-Z][\\w&.'-]+(?:\\s+[A-Z][\\w&.'-]+)?)\\s*:\\s+\\S")
    private val NOT_A_NAME = setOf(
        "date", "time", "note", "notice", "reminder", "venue", "subject", "hi", "hello", "dear", "update", "alert",
        "important", "re", "fwd", "fw", "poll", "today", "tomorrow", "urgent", "info", "attention", "ps", "ok", "sir", "madam",
        "the", "your", "order", "refund", "bill", "otp", "link", "pnr",
    )

    fun guessCounterparty(text: String): String? {
        FROM.find(text)?.let { return it.groupValues[1].trim() }
        HEADER.find(text)?.groupValues?.get(1)?.trim()?.takeIf { h -> h.lowercase() !in NOT_A_NAME && h.split(' ').first().lowercase() !in NOT_A_NAME }
            ?.let { return it }
        KNOWN_PARTY.find(text)?.let { m -> return KNOWN_PARTY_CASE[m.value.lowercase()] ?: m.value }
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
            CardType.Renewal -> firstWords(text, "Cancel or keep")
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
