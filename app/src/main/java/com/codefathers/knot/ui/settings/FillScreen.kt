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
    val context = LocalContext.current
    val saved = remember { ProfileStore.load(context) }
    var p by remember { mutableStateOf(saved) }
    var on by remember { mutableStateOf(fillIsOn(context)) }
    var savedNote by remember { mutableStateOf(false) }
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
                TextButton(onClick = onBack) { Text("Back") }
                Text("Knot Fill", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Fills sign-up and other forms in any app from the details below. You see \"Fill with Knot\" on the form, and nothing is typed until you tap it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                )
            }
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (on) "Knot Fill is on" else "Knot Fill is off", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (on) "Android asks Knot when you open a form." else "Pick Knot as the autofill service. Your password manager can stay in charge of passwords in the browser.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        if (!on) Button(onClick = { askForFill(context) }) { Text("Turn on") }
                    }
                }
            }
            item { Field("Full name", p.name) { p = p.copy(name = it) } }
            item { Field("Email", p.email, KeyboardType.Email) { p = p.copy(email = it) } }
            item { Field("Phone", p.phone, KeyboardType.Phone) { p = p.copy(phone = it) } }
            item { Field("Date of birth (dd/mm/yyyy)", p.dob, KeyboardType.Number) { p = p.copy(dob = it) } }
            item { Field("College", p.college) { p = p.copy(college = it) } }
            item { Field("Roll / register number", p.roll) { p = p.copy(roll = it) } }
            item { Field("Address", p.address) { p = p.copy(address = it) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { Field("City", p.city) { p = p.copy(city = it) } }
                    Column(Modifier.weight(1f)) { Field("State", p.state) { p = p.copy(state = it) } }
                }
            }
            item { Field("Pincode", p.pincode, KeyboardType.Number) { p = p.copy(pincode = it) } }
            item {
                Button(
                    onClick = { ProfileStore.save(context, p.trimmed()); savedNote = true },
                    enabled = p != saved || !savedNote,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) { Text(if (savedNote) "Saved" else "Save") }
            }
            if (shopInstalled(context)) item {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Watch Knot Agent do it", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Knot Agent opens Demo Shop's sign-up form and fills it step by step with Stop and Take over on screen. It leaves the password, \"I agree\" and Create account to you.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { com.codefathers.knot.act.agent.KnotAgent.start(context, signUpScript(ProfileStore.load(context))) },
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

private fun Profile.trimmed() = Profile(
    name.trim(), email.trim(), phone.trim(), dob.trim(), college.trim(), roll.trim(), address.trim(), city.trim(), state.trim(), pincode.trim(),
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

/** Demo Shop's sign-up labels, filled from the Knot Fill profile (empty ones are skipped). */
private fun signUpScript(p: Profile) = com.codefathers.knot.act.agent.Scripts.signUp(
    listOf(
        "Full name" to p.name, "Email" to p.email, "Mobile number (10 digits)" to Profile.tenDigits(p.phone),
        "Date of birth (dd/mm/yyyy)" to p.dob, "College" to p.college, "Register number" to p.roll,
        "Address" to p.address, "City" to p.city, "PIN code" to p.pincode,
    ).filter { it.second.isNotBlank() },
)
