package com.codefathers.knot.act

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.promise.DayPass
import com.codefathers.knot.promise.LeaveBy
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bundles: one tap runs a set of actions the user has looked over. A train ticket gets the
 * calendar, the lock-screen pass on the day, a message for family and a leave-by alarm. Steps
 * that stay inside Knot run at once; steps that open another app open one after another, each
 * waiting for the user to come back.
 */
object Bundles {
    enum class Step {
        /** Inside Knot: pinned countdown, lock-screen pass, leave-by alarm. */
        Countdown, DayPass, LeaveBy,
        /** Opens another app. */
        Calendar, Share, Pay;

        val opensApp get() = this in setOf(Calendar, Share, Pay)
    }

    data class Kit(val name: String, val steps: List<Step>)

    fun kit(k: Knot): Kit? {
        if (k.status != Status.Open || k.dueAt == null) return null
        val leave = if (LeaveBy.canLeave(k)) Step.LeaveBy else null
        val kit = when {
            k.type == CardType.Travel -> Kit("Get ready for the trip", listOfNotNull(Step.Calendar, Step.DayPass, leave, Step.Share))
            k.type == CardType.Event -> Kit("Get ready for it", listOfNotNull(Step.Calendar, Step.DayPass, leave.takeIf { k.place != null }, Step.Share))
            k.type == CardType.Bill && k.direction == Direction.YouOwe ->
                Kit("Get this bill paid", listOfNotNull(Step.Countdown, Step.Calendar, Step.Pay.takeIf { k.refList.any { it.first == Entity.Kind.UpiId.name } }))
            (k.type == CardType.Refund || k.type == CardType.Iou) && k.direction == Direction.OwedToYou ->
                Kit("Do all of these", listOf(Step.Countdown, Step.Calendar))
            else -> null
        }
        return kit?.takeIf { it.steps.size >= 2 }
    }

    /** Knot's own steps first (they're instant), then the apps; paying always comes last. */
    fun order(steps: List<Step>): List<Step> = steps.sortedBy { if (it == Step.Pay) 3 else if (it.opensApp) 1 else 0 }

    /** The message for family: what, when, where, seat/coach and PNR. No amounts, no source text. */
    fun familyText(k: Knot): String {
        val due = k.dueAt?.let(::localOf)
        val whenLine = due?.let { d -> d.toLocalDate().format(DAY) + if (k.dueHasTime) ", " + fmtTime(d.toLocalTime()) else "" }
        return listOfNotNull(
            k.title,
            whenLine,
            k.place,
            DayPass.details(k).joinToString(" · ").takeIf { it.isNotBlank() },
        ).joinToString("\n")
    }

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
}
