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

/**
 * Knot's on-phone AI: ready, downloading, waiting for Wi-Fi, or a one-time question before a
 * 2.6 GB download. Model names, sizes on disk and processors stay in Settings > For developers > Lab.
 */
@Composable
fun ModelCard() {
    val context = LocalContext.current
    val profile = remember { DeviceProfile.of(context) }
    val progress by remember { ModelDownload.progress(context) }.collectAsState(initial = null)
    val missing = remember(progress?.state) { ModelDownload.missing(context, profile) }
    val hasOne = remember(progress?.state) { Gemma.candidates(context).isNotEmpty() }
    val gb = ModelDownload.totalBytes(missing) / 1e9

    com.codefathers.knot.ui.components.CardSurface(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val p = progress
            when {
                missing.isEmpty() -> {
                    Text("Ready. Knot now works offline", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Knot's AI is on this phone, so your messages are read here and never sent anywhere.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                p?.state == WorkInfo.State.RUNNING -> {
                    Text("Downloading Knot's AI", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(
                        progress = { p.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Text(
                        if (p.file?.startsWith("checking") == true) "Checking the file"
                        else "%.1f of %.1f GB. Only once. You can keep using Knot meanwhile.".format(p.done / 1e9, p.total / 1e9),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                p?.state == WorkInfo.State.ENQUEUED -> {
                    Text("Waiting for Wi-Fi", style = MaterialTheme.typography.titleMedium)
                    Text("%.1f GB, only once. Until then Knot uses simpler built-in rules.".format(gb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { ModelConsent.start(context, mobileData = true) }) { Text("Use mobile data instead") }
                }
                else -> {
                    Text(if (hasOne) "A better AI for this phone" else "Download Knot's AI", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Knot needs a %.1f GB download, once. Then it reads messages in any language, offline. Wi-Fi is best.".format(gb) +
                            when (p?.error) {
                                "space" -> " Last time there wasn't enough free space."
                                "network" -> " Last time the connection kept dropping."
                                "check" -> " Last time the file came through broken, so Knot threw it away."
                                else -> ""
                            },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(colors = com.codefathers.knot.ui.components.ctaColors(), onClick = { ModelConsent.start(context) }, shape = RoundedCornerShape(14.dp)) { Text("Download on Wi-Fi") }
                        TextButton(onClick = { ModelConsent.start(context, mobileData = true) }) { Text("Use mobile data") }
                    }
                }
            }
        }
    }
}
