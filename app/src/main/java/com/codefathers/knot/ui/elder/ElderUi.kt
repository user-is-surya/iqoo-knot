package com.codefathers.knot.ui.elder

import android.content.ActivityNotFoundException
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.ui.theme.KnotColors
import kotlinx.coroutines.launch

/**
 * Elder mode's "Read aloud" on a knot: one big button, and the language to read it in
 * (the card's own language unless the user picked one in Settings).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadAloud(k: Knot) {
    val context = LocalContext.current
    val prefs = Elder.state(context).value
    if (!prefs.on) return
    val scope = rememberCoroutineScope()
    val key = "knot-${k.id}"
    var lang by remember(k.id) { mutableStateOf(prefs.lang ?: SpeakLang.guess(k.sourceText + " " + k.title)) }
    var missing by remember(k.id) { mutableStateOf<SpeakLang?>(null) }
    val speakingNow = Voice.speaking.value == key

    fun read(l: SpeakLang) {
        scope.launch {
            missing = null
            when (val r = Voice.say(context, Spoken.of(k, l), l, prefs.slow, key)) {
                is Voice.Said.Missing -> missing = r.lang
                Voice.Said.NoEngine -> missing = l
                Voice.Said.Ok -> com.codefathers.knot.lab.Lab.logAsync("read_aloud", k.id, k.title, l.tag)
            }
        }
    }

    LaunchedEffect(k.id) { if (prefs.autoRead) read(lang) }
    DisposableEffect(k.id) { onDispose { if (Voice.speaking.value == key) Voice.stop() } }

    Surface(color = KnotColors.Saffron.copy(alpha = 0.16f), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { if (speakingNow) Voice.stop() else read(lang) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = com.codefathers.knot.ui.theme.Brand.look.cta, contentColor = androidx.compose.ui.graphics.Color.White),
            ) { Text(if (speakingNow) "Stop reading" else "Read aloud", style = MaterialTheme.typography.titleLarge) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in SpeakLang.entries) {
                    FilterChip(selected = l == lang, onClick = { lang = l; read(l) }, label = { Text(l.label) })
                }
            }
            missing?.let { m ->
                Text(
                    "This phone doesn't have a ${m.name} voice yet. You can download it once; after that it reads without internet.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        try { context.startActivity(Voice.installIntent()) } catch (_: ActivityNotFoundException) {}
                    }, shape = RoundedCornerShape(14.dp)) { Text("Get the ${m.name} voice") }
                    if (m != SpeakLang.English) TextButton(onClick = { lang = SpeakLang.English; read(SpeakLang.English) }) { Text("Read in English") }
                }
            }
        }
    }
}

/** The Elder mode block in Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ElderSettingsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = Elder.state(context).value
    var missing by remember { mutableStateOf<SpeakLang?>(null) }
    fun update(p: ElderPrefs) = Elder.set(context, p)

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Elder mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Bigger text across Knot, and a Read aloud button on every knot, in Tamil, Hindi or English. For parents and grandparents.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = prefs.on, onCheckedChange = { update(prefs.copy(on = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = com.codefathers.knot.ui.theme.Brand.look.cta, checkedThumbColor = androidx.compose.ui.graphics.Color.White, checkedBorderColor = androidx.compose.ui.graphics.Color.Transparent),
                )
            }
            if (!prefs.on) return@Column

            Text("Text size", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = prefs.scale < 1.4f, onClick = { update(prefs.copy(scale = 1.3f)) }, label = { Text("Large") })
                FilterChip(selected = prefs.scale >= 1.4f, onClick = { update(prefs.copy(scale = 1.5f)) }, label = { Text("Larger") })
            }
            Text("Read knots in", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = prefs.lang == null, onClick = { update(prefs.copy(lang = null)) }, label = { Text("Each knot's own language") })
                for (l in SpeakLang.entries) FilterChip(selected = prefs.lang == l, onClick = { update(prefs.copy(lang = l)) }, label = { Text(l.label) })
            }
            SwitchRow("Speak a little slower", prefs.slow) { update(prefs.copy(slow = it)) }
            SwitchRow("Read a knot as soon as I open it", prefs.autoRead) { update(prefs.copy(autoRead = it)) }
            OutlinedButton(onClick = {
                val l = prefs.lang ?: when (java.util.Locale.getDefault().language) { "ta" -> SpeakLang.Tamil; "hi" -> SpeakLang.Hindi; else -> SpeakLang.English }
                scope.launch {
                    missing = (Voice.say(context, SAMPLE.getValue(l), l, prefs.slow, "sample") as? Voice.Said.Missing)?.lang
                }
            }, shape = RoundedCornerShape(14.dp)) { Text("Try the voice") }
            missing?.let { m ->
                TextButton(onClick = { try { context.startActivity(Voice.installIntent()) } catch (_: ActivityNotFoundException) {} }) {
                    Text("No ${m.name} voice yet. Get it")
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = com.codefathers.knot.ui.theme.Brand.look.cta, checkedThumbColor = androidx.compose.ui.graphics.Color.White, checkedBorderColor = androidx.compose.ui.graphics.Color.Transparent))
    }
}

private val SAMPLE = mapOf(
    SpeakLang.English to "This is how Knot will read your knots. Arjun owes you 300 rupees. Due tomorrow.",
    SpeakLang.Tamil to "Knot உங்கள் நினைவூட்டல்களை இப்படிப் படிக்கும். அர்ஜுன் உங்களுக்கு 300 ரூபாய் தர வேண்டும். கடைசி நாள்: நாளை.",
    SpeakLang.Hindi to "Knot आपके काम ऐसे पढ़कर सुनाएगा। अर्जुन को आपको 300 रुपये देने हैं। आखिरी तारीख: कल।",
)
