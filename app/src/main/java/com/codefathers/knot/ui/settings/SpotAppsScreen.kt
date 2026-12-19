package com.codefathers.knot.ui.settings

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.codefathers.knot.capture.spot.KnotNotificationListener
import com.codefathers.knot.capture.spot.Spotter

/** Which apps "Knot noticed a promise" may look at. Each one is off until you switch it on. */
@Composable
fun SpotAppsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(KnotNotificationListener.allowed(context)) }
    var picked by remember { mutableStateOf(Spotter.picked(context)) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { allowed = KnotNotificationListener.allowed(context) } }
    val apps = remember { candidates(context) }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                com.codefathers.knot.ui.components.BackButton(onBack)
                Text("Apps Knot may notice", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "When a notification from one of these holds a promise (a refund date, a pickup, money someone owes you), Knot asks \"Tie it?\". It reads them on this phone and keeps nothing unless you tap.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                if (!allowed) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Let Knot see notifications", style = MaterialTheme.typography.titleMedium)
                            Text("Android asks once. You can take it back any time.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = { runCatching { context.startActivity(KnotNotificationListener.settingsIntent(context)) } }, modifier = Modifier.padding(top = 8.dp)) { Text("Allow") }
                        }
                    }
                }
            }
            items(apps, key = { it.first }) { (pkg, label) ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = com.codefathers.knot.ui.theme.Radii.card, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Switch(checked = pkg in picked, onCheckedChange = { on ->
                            Spotter.setPicked(context, pkg, on); picked = Spotter.picked(context)
                        })
                    }
                }
            }
            item {
                Text(
                    "Banking and UPI apps aren't listed: with \"Untie from SMS\" on, Knot only checks them for money coming back.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** Suggested apps that are installed, plus any app that has posted since the spotter was on. */
private fun candidates(context: Context): List<Pair<String, String>> {
    val pm = context.packageManager
    fun label(pkg: String) = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
    return (Spotter.SUGGESTED + Spotter.seen(context))
        .distinct()
        .filter { it != context.packageName && it !in Spotter.MONEY_APPS }
        .mapNotNull { pkg -> label(pkg)?.let { pkg to it } }
        .sortedBy { it.second.lowercase() }
}
