package com.codefathers.knot.ui.settings

import com.codefathers.knot.ui.components.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
                KnotTopBar("Settings", onBack, sub = "Everything here runs on this phone.")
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
                RowGroup {
                    KnotRow("Set up", "Digital assistant, side key, model and permissions", KnotIcons.Check, onClick = { onOpen("setup") })
                    RowDivider()
                    KnotRow("Privacy", "What stays on this phone, and the 0 bytes sent counter", KnotIcons.Shield, onClick = { onOpen("privacy") })
                    RowDivider()
                    KnotRow("Activity", "Everything Knot did, step by step", KnotIcons.Activity, onClick = { onOpen("activity") })
                    RowDivider()
                    KnotRow("Lab", "Speed, memory and battery, measured on this phone", KnotIcons.Lab, onClick = { onOpen("lab") })
                    RowDivider()
                    KnotRow("Knot Fill", "Your details for sign-up forms in any app", KnotIcons.Fill, onClick = { onOpen("fill") })
                    RowDivider()
                    KnotRow("Demo kit", "The five demo flows, one tap each, on sample messages", KnotIcons.Thread, onClick = { onOpen("demo") })
                }
            }
            item { com.codefathers.knot.ui.elder.ElderSettingsCard() }
            item { com.codefathers.knot.ui.widget.WidgetPinRow() }
            item { SectionTitle("Helpers") }
            item {
              RowGroup {
               Feature.entries.forEachIndexed { i, f ->
                if (i > 0) RowDivider()
                val enabled = f in on
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(f.title, style = MaterialTheme.typography.titleMedium)
                            Text(f.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (f == Feature.PromiseSpotter && enabled) KnotButton("Pick apps", { onOpen("spot") }, kind = ButtonKind.Quiet)
                        }
                        Spacer(Modifier.width(12.dp))
                        KnotSwitch(
                            checked = enabled,
                            modifier = Modifier.semantics { contentDescription = f.title },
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
                                if (want) onFeatureNeedsSetup(f)
                            },
                        )
                }
               }
              }
            }
        }
    }
}
