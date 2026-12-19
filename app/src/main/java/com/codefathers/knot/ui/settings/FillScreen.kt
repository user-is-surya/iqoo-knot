package com.codefathers.knot.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.codefathers.knot.act.fill.Profile
import com.codefathers.knot.act.fill.ProfileStore
import com.codefathers.knot.act.fill.Personas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip

/** Is Knot the phone's autofill service? */
fun fillIsOn(context: Context): Boolean =
    runCatching { context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true }.getOrDefault(false)

/** Opens the system "Autofill service" picker with Knot preselected. */
fun askForFill(context: Context) {
    val i = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(i) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}

@Composable
fun FillScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    // personas hold your phone, email and address: no screenshots of this screen
    com.codefathers.knot.ui.components.SecureScreen()
    val context = LocalContext.current
    var savedNote by remember { mutableStateOf(false) }
    var savedAll by remember { mutableStateOf(ProfileStore.loadAll(context)) }
    var all by remember { mutableStateOf(savedAll) }
    var idx by remember { mutableStateOf(0) }
    val saved = savedAll.getOrElse(idx) { Profile() }
    val p = all.getOrElse(idx) { Profile() }
    fun edit(n: Profile) { all = all.toMutableList().also { it[idx] = n }; savedNote = false }
    var on by remember { mutableStateOf(fillIsOn(context)) }
    // coming back from the system picker: check again
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { on = fillIsOn(context) } }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                com.codefathers.knot.ui.components.BackButton(onBack)
                Text("Knot Fill", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Fills sign-up and other forms in any app from the details below. Keep one persona per side of your life. On a form you see \"Fill as Personal\", \"Fill as Work\" and so on, the right one first, and nothing is typed until you tap it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                )
            }
            item {
                com.codefathers.knot.ui.components.CardSurface(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (on) "Knot Fill is on" else "Knot Fill is off", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (on) "Android asks Knot when you open a form." else "Pick Knot as the autofill service. Your password manager can stay in charge of passwords in the browser.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        if (!on) Button(colors = com.codefathers.knot.ui.components.ctaColors(), onClick = { askForFill(context) }) { Text("Turn on") }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    all.forEachIndexed { i, persona ->
                        FilterChip(selected = i == idx, onClick = { idx = i }, label = { Text(persona.label) })
                    }
                    val missing = Personas.STARTERS.firstOrNull { s -> all.none { it.label.equals(s, true) } }
                    if (missing != null) AssistChip(
                        onClick = { all = all + Profile(label = missing); idx = all.size - 1; savedNote = false },
                        label = { Text("+ $missing") },
                    )
                }
            }
            item { Field("Persona name", p.label) { edit(p.copy(label = it)) } }
            item { Field("Full name", p.name) { edit(p.copy(name = it)) } }
            item { Field("Email", p.email, KeyboardType.Email) { edit(p.copy(email = it)) } }
            item { Field("Phone", p.phone, KeyboardType.Phone) { edit(p.copy(phone = it)) } }
            item { Field("Date of birth (dd/mm/yyyy)", p.dob, KeyboardType.Number) { edit(p.copy(dob = it)) } }
            item { Field("College", p.college) { edit(p.copy(college = it)) } }
            item { Field("Roll / register number", p.roll) { edit(p.copy(roll = it)) } }
            item { Field("Address", p.address) { edit(p.copy(address = it)) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { Field("City", p.city) { edit(p.copy(city = it)) } }
                    Column(Modifier.weight(1f)) { Field("State", p.state) { edit(p.copy(state = it)) } }
                }
            }
            item { Field("Pincode", p.pincode, KeyboardType.Number) { edit(p.copy(pincode = it)) } }
            item { Field("Company", p.company) { edit(p.copy(company = it)) } }
            item { Field("Job title", p.jobTitle) { edit(p.copy(jobTitle = it)) } }
            item {
                Field("Use first in (apps or sites, comma separated)", p.apps.joinToString(", ")) {
                    edit(p.copy(apps = it.split(',').map(String::trim).filter(String::isNotEmpty)))
                }
            }
            item {
                Button(colors = com.codefathers.knot.ui.components.ctaColors(), 
                    onClick = {
                        val clean = all.map { it.trimmed() }.filter { !it.isEmpty || it.label in Personas.STARTERS.take(1) }.ifEmpty { listOf(Profile()) }
                        ProfileStore.saveAll(context, clean); savedAll = clean; all = clean; idx = idx.coerceAtMost(clean.size - 1); savedNote = true
                    },
                    enabled = all != savedAll || !savedNote,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) { Text(if (savedNote) "Saved" else "Save") }
            }
            if (shopInstalled(context)) item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Watch Knot Agent do it", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Knot reads Demo Shop's sign-up form and fills it as ${p.label}, step by step, with Stop and Take over on screen. It leaves the password, \"I agree\" and Create account to you. Same pilot as Spotify or Netflix, but nothing leaves the phone.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(colors = com.codefathers.knot.ui.components.ctaColors(), 
                            onClick = {
                                com.codefathers.knot.act.agent.KnotAgent.pilot(
                                    context, com.codefathers.knot.act.agent.Goal.SignUp, "Demo Shop", p,
                                    pkg = null, url = null, component = com.codefathers.knot.act.agent.Scripts.SHOP to "${com.codefathers.knot.act.agent.Scripts.SHOP}.SignUpActivity",
                                )
                            },
                            enabled = !saved.isEmpty || !p.isEmpty,
                            modifier = Modifier.padding(top = 8.dp),
                        ) { Text("Fill Demo Shop sign-up") }
                    }
                }
            }
            item {
                Text("Never filled", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp))
                Text(
                    "Passwords, OTPs, PINs, card and bank details, Aadhaar and PAN. Knot doesn't store them, and boxes that ask for them are skipped. Your details are encrypted on this phone and every fill is in the activity log.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun Profile.trimmed() = copy(
    label = label.trim().ifBlank { "Personal" }, name = name.trim(), email = email.trim(), phone = phone.trim(), dob = dob.trim(),
    college = college.trim(), roll = roll.trim(), address = address.trim(), city = city.trim(), state = state.trim(),
    pincode = pincode.trim(), company = company.trim(), jobTitle = jobTitle.trim(),
)

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun shopInstalled(context: Context) =
    runCatching { context.packageManager.getPackageInfo(com.codefathers.knot.act.agent.Scripts.SHOP, 0); true }.getOrDefault(false)

