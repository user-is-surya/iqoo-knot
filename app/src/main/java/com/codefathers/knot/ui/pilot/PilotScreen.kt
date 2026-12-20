package com.codefathers.knot.ui.pilot

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.codefathers.knot.KnotApp
import com.codefathers.knot.act.agent.Goal
import com.codefathers.knot.act.agent.KnotAgent
import com.codefathers.knot.act.agent.KnownService
import com.codefathers.knot.act.agent.Services
import com.codefathers.knot.act.fill.Personas
import com.codefathers.knot.act.fill.ProfileStore
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.promise.Trials
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * "Sign me up": Knot opens the app or site and does the boring part of signing up, logging in
 * or finding the cancel button, with the persona you pick. You type passwords and OTPs, you
 * press the final button. A free trial becomes a knot that warns before it turns paid.
 */
@Composable
fun PilotScreen(onBack: () -> Unit, start: String? = null, onEditPersonas: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    // read again on every return, so details filled in Knot Fill show up straight away
    var personas by remember { mutableStateOf(ProfileStore.loadAll(context)) }
    val asked = start?.split('|')
    var goal by remember(start) { mutableStateOf(asked?.getOrNull(0)?.let { g -> Goal.entries.firstOrNull { it.name == g } } ?: Goal.SignUp) }
    // only apps that are really on this phone are suggested, never a wall of brands
    val onPhone = remember { Services.ALL.filter { context.packageManager.getLaunchIntentForPackage(it.pkg) != null }.take(4) }
    // nothing is picked for you: the app comes from the request, or from your tap
    var service by remember(start) { mutableStateOf<KnownService?>(asked?.getOrNull(1)?.let(Services::find)) }
    val askedPersona = asked?.getOrNull(2)?.takeIf { it.isNotBlank() }
    var other by remember { mutableStateOf("") }
    var persona by remember { mutableIntStateOf(0) }
    var trial by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<String?>(null) }
    var days by remember { mutableIntStateOf(30) }
    var price by remember { mutableStateOf("") }
    var reader by remember { mutableStateOf(KnotReaderService.active != null) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            reader = KnotReaderService.active != null
            personas = ProfileStore.loadAll(context)
        }
    }
    // the right persona for the app, unless you picked one
    LaunchedEffect(service, personas) {
        val named = askedPersona?.let { a -> personas.indexOfFirst { it.label.equals(a, true) } }?.takeIf { it >= 0 }
        service?.let { s -> persona = named ?: personas.indexOf(Personas.pick(personas, s.pkg, null)).coerceAtLeast(0) }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                com.codefathers.knot.ui.components.KnotTopBar(
                    "Get in, get out", onBack,
                    sub = "Sign up, log in or cancel a plan in any app. Knot does the boring steps, you keep the keys.",
                )
            }
            item { WhoDoesWhat() }
            if (!reader) item {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Knot needs screen reading on to do this.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(8.dp))
                        com.codefathers.knot.ui.components.KnotButton("Turn on", { runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } })
                    }
                }
            }
            item {
                com.codefathers.knot.ui.components.Segmented(
                    listOf(Goal.SignUp, Goal.LogIn, Goal.Cancel), goal,
                    label = { g -> when (g) { Goal.SignUp -> "Sign up"; Goal.LogIn -> "Log in"; else -> "Cancel a plan" } },
                    onSelect = { goal = it },
                )
            }
            item {
                com.codefathers.knot.ui.components.SectionTitle("Which app or website?")
                OutlinedTextField(
                    value = other.ifBlank { service?.name.orEmpty() },
                    onValueChange = { other = it; service = if (it.isBlank()) null else Services.find(it) },
                    placeholder = { Text("Spotify, irctc.co.in, any site") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
                if (onPhone.isNotEmpty()) {
                    Text("On this phone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in onPhone) FilterChip(selected = service == s && other.isBlank(), onClick = { service = s; other = "" }, label = { Text(s.name) })
                    }
                }
            }
            if (goal != Goal.Cancel) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.codefathers.knot.ui.components.SectionTitle("Your details", Modifier.weight(1f))
                    com.codefathers.knot.ui.components.KnotButton("Edit details", onEditPersonas, kind = com.codefathers.knot.ui.components.ButtonKind.Quiet)
                }
                if (personas.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    personas.forEachIndexed { i, p ->
                        FilterChip(selected = persona == i, onClick = { persona = i }, label = { Text(p.label + if (p.isEmpty) " (empty)" else "") })
                    }
                }
                val chosen = personas.getOrNull(persona) ?: personas.firstOrNull()
                val missing = chosen?.let { PilotRules.missing(goal, it.name, it.email, it.phone) }
                if (chosen != null && missing == null) Text(
                    listOf(chosen.name, chosen.email).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (missing != null) com.codefathers.knot.ui.components.CardSurface(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(missing, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        com.codefathers.knot.ui.components.KnotButton("Fill them", onEditPersonas)
                    }
                }
            }
            if (goal == Goal.SignUp) item {
                com.codefathers.knot.ui.components.CardSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("It's a free trial", style = MaterialTheme.typography.titleMedium)
                                Text("Tie a knot so it can't quietly turn paid.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            com.codefathers.knot.ui.components.KnotSwitch(checked = trial, onCheckedChange = { trial = it })
                        }
                        if (trial) {
                            com.codefathers.knot.ui.components.Segmented(
                                listOf(7, 14, 30, 90), days, label = { if (it < 30) "${it / 7} wk" else "${it / 30} mo" }, onSelect = { days = it },
                                modifier = Modifier.padding(top = 10.dp),
                            )
                            OutlinedTextField(
                                value = price, onValueChange = { price = it.filter(Char::isDigit).take(6) },
                                label = { Text("Price after, ₹ a month (optional)") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
            item {
                val name = service?.name ?: other.trim().ifBlank { "this app" }
                val chosen = personas.getOrNull(persona) ?: personas.firstOrNull()
                val detailsOk = goal == Goal.Cancel || chosen != null && PilotRules.missing(goal, chosen.name, chosen.email, chosen.phone) == null
                com.codefathers.knot.ui.components.KnotButton(
                    text = when (goal) { Goal.SignUp -> "Sign me up on $name"; Goal.LogIn -> "Log me in to $name"; Goal.Cancel -> "Walk me to cancel $name" },
                    enabled = reader && (service != null || other.isNotBlank()) && detailsOk,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    onClick = {
                        val s = service
                        val p = personas.getOrElse(persona) { personas.first() }
                        // a typed website wins over the app: the app may already be signed in to someone else
                        val site = other.trim().takeIf { it.isNotBlank() && ('.' in it || s == null) }?.let { if (it.startsWith("http")) it else "https://$it" }
                        val (pkg, url) = when (goal) {
                            Goal.SignUp -> if (site != null) null to site else s?.pkg to s?.signUpUrl
                            Goal.LogIn -> if (site != null) null to site else s?.pkg to s?.logInUrl
                            Goal.Cancel -> null to (site ?: s?.cancelUrl ?: Services.playSubscriptions(s?.pkg))
                        }
                        val tieIt = goal == Goal.SignUp && trial
                        val pricePaise = price.toLongOrNull()?.times(100)
                        val g = goal
                        sent = PilotRules.sentLine(g, name)
                        KnotAgent.pilot(context, g, name, p, pkg, url) { finished ->
                            if (finished && tieIt) {
                                CoroutineScope(Dispatchers.IO).launch {
                                    Trials.tieTrial(KnotApp.instance.repository, name, s?.pkg, days, pricePaise, p.label)
                                }
                            }
                        }
                    },
                )
            }
            sent?.let { line ->
                item { Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            item {
                com.codefathers.knot.ui.components.SectionTitle("What Knot never does")
                Text(
                    "It never types or keeps a password, OTP, PIN, card or Aadhaar number. It never presses Create account, Pay, Agree, Confirm or Cancel subscription. It skips Google and Facebook sign-in. Every step is in Activity, and Stop is always on screen. The screen is read on this phone. Nothing is sent anywhere.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The deal in three lines: what Knot does, and what only you do. */
@Composable
private fun WhoDoesWhat() {
    val cs = MaterialTheme.colorScheme
    com.codefathers.knot.ui.components.CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Step("Knot", "Opens the app and fills your name, email, phone and the rest from Knot Fill.", cs.tertiary)
            Step("You", "Type the password or OTP, and press Create account, Pay or Cancel yourself.", com.codefathers.knot.ui.theme.KnotColors.Saffron)
            Step("Knot", "Turns a free trial into a knot that warns you two days before it goes paid.", cs.tertiary)
        }
    }
}

@Composable
private fun Step(who: String, what: String, tone: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            who.uppercase(), style = MaterialTheme.typography.labelMedium, color = tone,
            modifier = Modifier.width(48.dp).padding(top = 2.dp),
        )
        Text(what, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Rules for the Get in, get out page, kept pure so they can be tested. */
object PilotRules {
    /**
     * Why the button can't run yet, or null when the details are enough. Signing up needs a name
     * and an email; logging in needs an email or a phone number. Cancelling needs nothing.
     */
    fun missing(goal: Goal, name: String, email: String, phone: String): String? = when (goal) {
        Goal.SignUp -> when {
            name.isBlank() && email.isBlank() -> "Add your name and email in Knot Fill first. Knot types them for you."
            name.isBlank() -> "Add your name in Knot Fill first."
            email.isBlank() -> "Add your email in Knot Fill first."
            else -> null
        }
        Goal.LogIn -> if (email.isBlank() && phone.isBlank()) "Add your email or phone in Knot Fill first." else null
        else -> null
    }

    /** Shown under the button after a tap, so it never looks like nothing happened. */
    fun sentLine(goal: Goal, app: String): String =
        if (goal == Goal.Cancel) "Knot opened the plan page for $app. You press the final cancel button yourself."
        else "Knot opened $app. Its Stop button stays on screen while it works. If you're already signed in there, there's nothing to do."
}
