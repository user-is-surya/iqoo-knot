package com.codefathers.knot.ui.ledger

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.codefathers.knot.act.ActionInput
import com.codefathers.knot.act.Actions
import com.codefathers.knot.act.Bundles
import com.codefathers.knot.act.Bundles.Step
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.lab.Lab
import com.codefathers.knot.promise.Countdown
import com.codefathers.knot.promise.DayPass
import com.codefathers.knot.promise.LeaveBy
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.ui.components.rupees
import kotlinx.coroutines.launch

/**
 * The bundle for this knot: every step listed, each one can be unticked, one button runs the rest.
 * Apps open one at a time; the next opens when the user comes back to Knot.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BundleCard(k: Knot) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = remember(k) { Actions.forInput(ActionInput.of(k), context).associateBy { it.id } }
    val steps = remember(k) { bundleSteps(k, actions.keys) }
    if (steps.isEmpty()) return
    val picked = remember(k) { mutableStateListOf<Step>().apply { addAll(steps) } }
    var lead by remember(k) { mutableStateOf(LeaveBy.lead(context, k.id) ?: LeaveBy.defaultLead(k)) }
    val queue = remember(k) { mutableStateListOf<Step>() }
    var away by remember(k) { mutableStateOf(false) }
    var done by remember(k) { mutableStateOf(0) }

    fun launch(s: Step) {
        val i = when (s) {
            Step.Calendar -> actions["calendar"]?.intent
            Step.Pay -> actions["upi"]?.let { Intent.createChooser(it.intent, "Pay with") }
            Step.Share -> Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Bundles.familyText(k)),
                "Send to family",
            )
            else -> null
        } ?: return
        away = Actions.launch(context, i, "bundle_" + s.name.lowercase())
        if (away) done++
    }

    // back from one app: open the next
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, k.id) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (away) {
                away = false
                if (queue.isNotEmpty()) launch(queue.removeAt(0))
            }
        }
    }

    Surface(color = KnotColors.Saffron.copy(alpha = 0.12f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Do all of these", style = MaterialTheme.typography.titleSmall)
            Text("One tap does all of these. Untick what you don't want.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (s in steps) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = s in picked, onCheckedChange = { if (it) picked.add(s) else picked.remove(s) })
                    Column(Modifier.weight(1f)) {
                        Text(label(s, k), style = MaterialTheme.typography.bodyMedium)
                        Text(hint(s, k, lead), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (s == Step.LeaveBy && s in picked) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 48.dp)) {
                        for (m in listOf(30, 60, 120, 180)) FilterChip(selected = lead == m, onClick = { lead = m }, label = { Text(leadText(m)) })
                    }
                }
            }
            val n = picked.size
            Button(colors = com.codefathers.knot.ui.components.ctaColors(), 
                onClick = {
                    val run = Bundles.order(steps.filter { it in picked })
                    done = 0
                    scope.launch {
                        for (s in run.filter { !it.opensApp }) {
                            when (s) {
                                Step.Countdown -> Countdown.start(context, k)
                                Step.DayPass -> {
                                    if (!Features.isOn(Feature.DayPass)) Features.set(context, Feature.DayPass, true)
                                    DayPass.schedule(context, k)
                                }
                                Step.LeaveBy -> LeaveBy.set(context, k, lead)
                                else -> {}
                            }
                            done++
                        }
                        Lab.logAsync("bundle", k.id, k.title, run.joinToString(",") { it.name })
                        queue.clear()
                        queue.addAll(run.filter { it.opensApp })
                        if (queue.isNotEmpty()) launch(queue.removeAt(0))
                    }
                },
                enabled = n > 0 && queue.isEmpty() && !away,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 6.dp),
            ) {
                Text(
                    when {
                        queue.isNotEmpty() || away -> "Doing ${done} of ${n}…"
                        done > 0 && done >= n -> "Done. Run again"
                        else -> "Do these $n"
                    },
                )
            }
        }
    }
}

/**
 * The steps the bundle card offers for this knot, or an empty list when there is no card (fewer
 * than 2 steps). A step that needs an app nobody has installed isn't offered. The knot page uses
 * this too, so a button that is already in the bundle isn't shown a second time.
 */
internal fun bundleSteps(k: Knot, actionIds: Set<String>): List<Step> {
    val kit = Bundles.kit(k) ?: return emptyList()
    val steps = kit.steps.filter { s ->
        when (s) {
            Step.Calendar -> "calendar" in actionIds
            Step.Pay -> "upi" in actionIds
            else -> true
        }
    }
    return if (steps.size < 2) emptyList() else steps
}

/** Action ids the bundle already covers, so the knot page doesn't repeat them as separate buttons. */
internal fun coveredBy(steps: List<Step>): Set<String> = buildSet {
    if (Step.Calendar in steps) add("calendar")
    if (Step.Pay in steps) add("upi")
}

private fun leadText(m: Int) = if (m < 60) "$m min" else "${m / 60} h"

private fun label(s: Step, k: Knot) = when (s) {
    Step.Calendar -> "Add to calendar"
    Step.DayPass -> "Ticket on the lock screen that day"
    Step.LeaveBy -> "Leave-by alarm"
    Step.Share -> "Send the details to family"
    Step.Countdown -> "Live countdown in the notifications"
    Step.Pay -> "Pay ${k.amountPaise?.let(::rupees) ?: ""} by UPI".replace("  ", " ")
}

private fun hint(s: Step, k: Knot, lead: Int) = when (s) {
    Step.Calendar -> "Opens your calendar with it filled in"
    Step.DayPass -> "From 7 AM till it's over"
    Step.LeaveBy -> "${leadText(lead)} before, with directions"
    Step.Share -> Bundles.familyText(k).lines().drop(1).joinToString(" · ").ifBlank { "You pick who" }
    Step.Countdown -> "A bar that fills up till it's due"
    Step.Pay -> "Your UPI app opens filled in. You enter the PIN"
}
