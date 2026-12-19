package com.codefathers.knot.promise

import androidx.compose.runtime.mutableStateOf
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.KnotRepository
import com.codefathers.knot.knots.Status
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * "Knot gets you in, and gets you out": a trial Knot signed you up for becomes a You owe knot
 * that warns before it turns paid (the free-trial guard), and the cancel walk-through asks
 * afterwards whether you did cancel, so the money saved is real and counted.
 */
object Trials {

    /** A cancel walk-through just ended for this knot: ask "Did you cancel?" when Knot opens. */
    val askCancelled = mutableStateOf<Long?>(null)

    const val CANCELLED = "Cancelled before it turned paid"

    fun trialKnot(service: String, pkg: String?, days: Int, pricePaise: Long?, persona: String, now: Long = System.currentTimeMillis()): Knot {
        val due = now + days * 86_400_000L
        val fmt = DateTimeFormatter.ofPattern("d MMM").withZone(ZoneId.systemDefault())
        val price = pricePaise?.let { " ₹${"%,d".format(it / 100)}/month after." } ?: ""
        return Knot(
            type = CardType.Renewal, direction = Direction.YouOwe,
            title = "$service free trial: cancel or keep",
            counterparty = service, amountPaise = pricePaise,
            dueAt = due, dueHasTime = false,
            dueExplanation = "$days-day trial from ${fmt.format(Instant.ofEpochMilli(now))} (when Knot signed you up as $persona), ends ${fmt.format(Instant.ofEpochMilli(due))}",
            duePhrase = "$days-day trial",
            baseAt = now, baseFromMessage = false,
            sourceText = "Knot signed you up for $service as $persona. $days-day free trial.$price",
            sourcePackage = pkg, sourceLabel = service,
            createdAt = now, updatedAt = now, filledBy = "agent",
        )
    }

    suspend fun tieTrial(repo: KnotRepository, service: String, pkg: String?, days: Int, pricePaise: Long?, persona: String): Long =
        repo.tie(trialKnot(service, pkg, days, pricePaise, persona))

    suspend fun markCancelled(repo: KnotRepository, id: Long) = repo.untie(id, CANCELLED)

    /** Open trials and renewals: what they'll cost a month, and what cancelling has saved so far. */
    data class Totals(val open: List<Knot>, val monthlyPaise: Long, val savedPaise: Long, val cancelled: Int)

    fun totals(renewals: List<Knot>): Totals {
        val open = renewals.filter { it.status == Status.Open }
        val cancelled = renewals.filter { it.status == Status.Done && it.untieNote == CANCELLED }
        return Totals(open, open.sumOf { it.amountPaise ?: 0L }, cancelled.sumOf { it.amountPaise ?: 0L }, cancelled.size)
    }

    /** The service a renewal knot is about, for the cancel walk-through. */
    fun serviceOf(k: Knot) = com.codefathers.knot.act.agent.Services.find("${k.counterparty.orEmpty()} ${k.title} ${k.sourceText.take(200)}")
        ?: com.codefathers.knot.act.agent.Services.byPackage(k.sourcePackage)
}
