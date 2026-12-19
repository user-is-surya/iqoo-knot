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
    val personas = remember { ProfileStore.loadAll(context) }
    val asked = start?.split('|')
    var goal by remember(start) { mutableStateOf(asked?.getOrNull(0)?.let { g -> Goal.entries.firstOrNull { it.name == g } } ?: Goal.SignUp) }
    var service by remember(start) { mutableStateOf<KnownService?>(asked?.getOrNull(1)?.let(Services::find) ?: Services.ALL.first()) }
    val askedPersona = asked?.getOrNull(2)?.takeIf { it.isNotBlank() }
    var other by remember { mutableStateOf("") }
    var persona by remember { mutableIntStateOf(0) }
    var trial by remember { mutableStateOf(true) }
    var days by remember { mutableIntStateOf(30) }
    var price by remember { mutableStateOf("") }
    var reader by remember { mutableStateOf(KnotReaderService.active != null) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { reader = KnotReaderService.active != null } }
    // the right persona for the app, unless you picked one
    LaunchedEffect(service) {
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
                    sub = "Knot opens the app and fills each step with your details. You type passwords and OTPs and press the final button. A free trial becomes a knot that warns you two days before it turns paid.",
                )
            }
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
                com.codefathers.knot.ui.components.SectionTitle("Where")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                    for (s in Services.ALL) FilterChip(selected = service == s && other.isBlank(), onClick = { service = s; other = "" }, label = { Text(s.name) })
                }
                OutlinedTextField(
                    value = other, onValueChange = { other = it; if (it.isNotBlank()) service = Services.find(it) },
                    label = { Text("Or any website (example.com)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            if (goal != Goal.Cancel) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.codefathers.knot.ui.components.SectionTitle("As", Modifier.weight(1f))
                    com.codefathers.knot.ui.components.KnotButton("Edit personas", onEditPersonas, kind = com.codefathers.knot.ui.components.ButtonKind.Quiet)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    personas.forEachIndexed { i, p ->
                        FilterChip(selected = persona == i, onClick = { persona = i }, label = { Text(p.label + if (p.isEmpty) " (empty)" else "") })
                    }
                }
            }
            if (goal == Goal.SignUp) item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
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
                                listOf(7, 14, 30, 90), days, label = { "$it days" }, onSelect = { days = it },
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
                com.codefathers.knot.ui.components.KnotButton(
                    text = when (goal) { Goal.SignUp -> "Sign me up on $name"; Goal.LogIn -> "Log me in to $name"; Goal.Cancel -> "Walk me to cancel $name" },
                    enabled = reader && (service != null || other.isNotBlank()),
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
