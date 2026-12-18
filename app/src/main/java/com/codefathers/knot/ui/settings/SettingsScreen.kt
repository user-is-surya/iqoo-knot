package com.codefathers.knot.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.codefathers.knot.capture.sweep.Sweeper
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}, onFeatureNeedsSetup: (Feature) -> Unit = {}) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by remember { Features.flow(context) }.collectAsState(Features.on)
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) scope.launch { Features.set(context, Feature.UntieSms, false) }
    }
    // the sweeper needs to see photos: ask when it's switched on, switch it back off if refused
    val askPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        scope.launch {
            if (Sweeper.canRead(context)) Sweeper.arm(context) else Features.set(context, Feature.ScreenshotSweeper, false)
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack) { Text("Back") }
                }
                Text("Settings", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Helpers you can switch on or off. All of them run on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
            }
            item {
                val saved by remember { Features.nameFlow(context) }.collectAsState("")
                var name by remember(saved) { mutableStateOf(saved) }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; scope.launch { Features.setName(context, it) } },
                    label = { Text("Your name") },
                    supportingText = { Text("So Knot can tell when a group mentions you. Add nicknames with commas.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                for (pair in listOf(listOf("Set up" to "setup", "Privacy" to "privacy"), listOf("Activity" to "activity", "Lab" to "lab"), listOf("Knot Fill" to "fill"))) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        for ((label, route) in pair) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp),
                                onClick = { onOpen(route) }, modifier = Modifier.weight(1f),
                            ) { Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 16.dp, horizontal = 14.dp)) }
                        }
                    }
                }
            }
            item { com.codefathers.knot.ui.elder.ElderSettingsCard() }
            item { com.codefathers.knot.ui.widget.WidgetPinRow() }
            item {
                Text("Helpers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            }
            items(Feature.entries, key = { it.key }) { f ->
                val enabled = f in on
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(f.title, style = MaterialTheme.typography.titleMedium)
                            Text(f.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (f == Feature.PromiseSpotter && enabled) TextButton(onClick = { onOpen("spot") }) { Text("Pick apps") }
                            if (f == Feature.RightPlace && enabled && !com.codefathers.knot.act.place.RightPlace.serviceOn(context)) {
                                TextButton(onClick = { com.codefathers.knot.act.place.RightPlace.openSettings(context) }) { Text("Turn on \"Knot right place\" in Accessibility") }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = enabled,
                            onCheckedChange = { want ->
                                scope.launch { Features.set(context, f, want) }
                                if (want && f == Feature.ScreenshotSweeper && !Sweeper.canRead(context)) {
                                    askPhotos.launch(
                                        if (android.os.Build.VERSION.SDK_INT >= 34) arrayOf(Sweeper.permission(), android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                                        else arrayOf(Sweeper.permission()),
                                    )
                                }
                                if (want && f == Feature.UntieSms &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECEIVE_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) askSms.launch(android.Manifest.permission.RECEIVE_SMS)
                                if (want && f == Feature.PromiseSpotter) onOpen("spot")
                                if (want && f == Feature.RightPlace && !com.codefathers.knot.act.place.RightPlace.serviceOn(context)) com.codefathers.knot.act.place.RightPlace.openSettings(context)
                                if (want) onFeatureNeedsSetup(f)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
    }
}
