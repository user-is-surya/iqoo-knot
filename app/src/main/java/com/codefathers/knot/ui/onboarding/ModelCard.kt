package com.codefathers.knot.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.codefathers.knot.understand.llm.DeviceProfile
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.llm.ModelDownload

/** Which Gemma this phone has, or the download that gets it (once, then offline for good). */
@Composable
fun ModelCard() {
    val context = LocalContext.current
    val profile = remember { DeviceProfile.of(context) }
    val progress by remember { ModelDownload.progress(context) }.collectAsState(initial = null)
    val missing = remember(progress?.state) { ModelDownload.missing(context, profile) }
    val model = remember(progress?.state) { Gemma.candidates(context).firstOrNull() }
    val gb = ModelDownload.totalBytes(missing) / 1e9

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val p = progress
            when {
                missing.isEmpty() -> {
                    Text("Gemma is on this phone", style = MaterialTheme.typography.titleMedium)
                    Text(
                        model?.let { "${it.label}, ${it.file.length() / 1_000_000} MB, on the ${it.proc.name}. Knot understands messages with it, offline." } ?: "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                p?.state == WorkInfo.State.RUNNING -> {
                    Text("Getting Gemma…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth())
                    Text(
                        if (p.file?.startsWith("checking") == true) "Checking the file…"
                        else "%.1f of %.1f GB. Once only: after this Knot never needs the internet.".format(p.done / 1e9, p.total / 1e9),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                p?.state == WorkInfo.State.ENQUEUED -> {
                    Text("Waiting for Wi-Fi to get Gemma", style = MaterialTheme.typography.titleMedium)
                    Text("%.1f GB, once. Knot uses its built-in rules until then.".format(gb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { ModelDownload.start(context, allowMobileData = true) }) { Text("Use mobile data instead") }
                }
                else -> {
                    Text(if (model != null) "A better Gemma for this phone" else "Get Gemma", style = MaterialTheme.typography.titleMedium)
                    val what = if (profile.tier == DeviceProfile.Tier.FLAGSHIP) "Gemma 4 E4B for the best reading, plus E2B for when the phone is hot"
                    else "Gemma 4 E2B"
                    Text(
                        "$what: %.1f GB, downloaded once from Hugging Face. Then everything runs offline.".format(gb) +
                            when (p?.error) { "space" -> " Not enough free space last time."; "network" -> " The connection kept dropping last time."; "check" -> " The last file didn't match its checksum, so it was thrown away."; else -> "" },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { ModelDownload.start(context) }, shape = RoundedCornerShape(14.dp)) { Text("Get it on Wi-Fi") }
                        TextButton(onClick = { ModelDownload.start(context, allowMobileData = true) }) { Text("Use mobile data") }
                    }
                }
            }
        }
    }
}
