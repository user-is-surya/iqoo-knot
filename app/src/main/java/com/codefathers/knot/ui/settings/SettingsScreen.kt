package com.codefathers.knot.ui.settings

import com.codefathers.knot.ui.components.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.codefathers.knot.capture.sweep.Sweeper
import com.codefathers.knot.capture.spot.KnotNotificationListener
import com.codefathers.knot.ui.onboarding.SetupSteps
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}, onFeatureNeedsSetup: (Feature) -> Unit = {}) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by remember { Features.flow(context) }.collectAsState(Features.on)

    // what Android really allows, checked again every time Knot comes back from Settings
    var smsOk by remember { mutableStateOf(SetupSteps.smsOn(context)) }
    var listenerOk by remember { mutableStateOf(KnotNotificationListener.allowed(context)) }
    // the user switched untie on and Android said no: show how to fix it, and finish the job on return
    var untieBlocked by remember { mutableStateOf(false) }
    var untieWanted by remember { mutableStateOf(false) }
    var devOpen by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            smsOk = SetupSteps.smsOn(context)
            listenerOk = KnotNotificationListener.allowed(context)
            if (untieWanted && SettingsLogic.untieReadyNow(smsOk, listenerOk)) {
                Features.set(context, Feature.UntieSms, true)
                untieWanted = false; untieBlocked = false
            }
        }
    }

    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        smsOk = SetupSteps.smsOn(context)
        if (ok || SettingsLogic.untieReadyNow(smsOk, listenerOk)) {
            scope.launch { Features.set(context, Feature.UntieSms, true) }
            untieWanted = false; untieBlocked = false
        } else {
            // denied, or Android didn't even show the question (blocked for apps installed from a file)
            scope.launch { Features.set(context, Feature.UntieSms, false) }
            untieWanted = true; untieBlocked = true
        }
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
                RowGroup {
                    KnotRow("Set up", "Side key, screen reading, reminders and the AI download", KnotIcons.Check, onClick = { onOpen("setup") })
                }
            }

            item { SectionTitle("You") }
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
                    KnotRow("Knot Fill", "Your details, ready for sign-up forms in any app", KnotIcons.Fill, onClick = { onOpen("fill") })
                }
            }
            item { com.codefathers.knot.ui.elder.ElderSettingsCard() }
            item { com.codefathers.knot.ui.widget.WidgetPinRow() }

            item { SectionTitle("Helpers") }
            item {
              RowGroup {
               Feature.entries.forEachIndexed { i, f ->
                if (i > 0) RowDivider()
                val featureOn = f in on
                val untie = SettingsLogic.untie(f == Feature.UntieSms && featureOn, smsOk, listenerOk)
                val checked = when (f) {
                    Feature.UntieSms -> SettingsLogic.untieChecked(untie)
                    Feature.PromiseSpotter -> SettingsLogic.spotterChecked(featureOn, listenerOk)
                    else -> featureOn
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(f.title, style = MaterialTheme.typography.titleMedium)
                            Text(f.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (f == Feature.UntieSms && untie == SettingsLogic.Untie.ByNotifications) Text(
                                "Working from bank notifications. SMS isn't allowed.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (f == Feature.PromiseSpotter && featureOn) {
                                if (!listenerOk) Text("Knot can't see notifications yet. Tap Pick apps to allow it.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                KnotButton("Pick apps", { onOpen("spot") }, kind = ButtonKind.Quiet)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        KnotSwitch(
                            checked = checked,
                            modifier = Modifier.semantics { contentDescription = f.title },
                            onCheckedChange = { want ->
                                when {
                                    f == Feature.UntieSms && want && !SettingsLogic.untieReadyNow(smsOk, listenerOk) -> {
                                        // turn it on only once Android allows it
                                        untieWanted = true
                                        askSms.launch(android.Manifest.permission.RECEIVE_SMS)
                                    }
                                    f == Feature.UntieSms && !want -> {
                                        untieWanted = false; untieBlocked = false
                                        scope.launch { Features.set(context, f, false) }
                                    }
                                    else -> scope.launch { Features.set(context, f, want) }
                                }
                                if (want && f == Feature.ScreenshotSweeper && !Sweeper.canRead(context)) {
                                    askPhotos.launch(
                                        if (android.os.Build.VERSION.SDK_INT >= 34) arrayOf(Sweeper.permission(), android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                                        else arrayOf(Sweeper.permission()),
                                    )
                                }
                                if (want && f == Feature.PromiseSpotter) onOpen("spot")
                                if (want) onFeatureNeedsSetup(f)
                            },
                        )
                }
                if (f == Feature.UntieSms && untieBlocked) UntieBlockedCard(
                    restricted = runCatching { SetupSteps.likelyRestricted(context) }.getOrDefault(false),
                    onAppInfo = { runCatching { context.startActivity(SetupSteps.appInfo(context).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                    onNotifications = { openListenerSettings(context) },
                )
               }
              }
            }

            item { SectionTitle("Privacy and activity") }
            item {
                RowGroup {
                    KnotRow("Privacy", "What stays on this phone, and a live count of what Knot sends", KnotIcons.Shield, onClick = { onOpen("privacy") })
                    RowDivider()
                    KnotRow("Activity", "Everything Knot did, step by step", KnotIcons.Activity, onClick = { onOpen("activity") })
                }
            }

            item {
                RowGroup {
                    KnotRow(
                        "Demo kit and Lab", "Sample messages to try Knot, and speed numbers from this phone", KnotIcons.Lab,
                        onClick = { devOpen = !devOpen },
                        trailing = { Text(if (devOpen) "Hide" else "Show", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) },
                    )
                    if (devOpen) {
                        RowDivider()
                        KnotRow("Demo kit", "Try every flow on sample messages, one tap each", KnotIcons.Thread, onClick = { onOpen("demo") })
                        RowDivider()
                        KnotRow("Lab", "For developers: speed, memory and battery from real runs", KnotIcons.Lab, onClick = { onOpen("lab") })
                    }
                }
            }
        }
    }
}

/** Android said no to SMS (or never asked): say so plainly and show the way round it. */
@Composable
private fun UntieBlockedCard(restricted: Boolean, onAppInfo: () -> Unit, onNotifications: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = com.codefathers.knot.ui.theme.Radii.card,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Android blocked SMS for Knot", style = MaterialTheme.typography.titleSmall)
            Text("Open App info, then Permissions, then SMS, and pick Allow.", style = MaterialTheme.typography.bodySmall)
            if (restricted) Text(
                "Greyed out? Knot was installed from a file, so Android locks this at first. In App info, tap ⋮ at the top right, then Allow restricted settings, then try again.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Or let Knot see bank notifications instead. That works too.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KnotButton("Open App info", onAppInfo)
                KnotButton("Use notifications", onNotifications, kind = ButtonKind.Quiet)
            }
        }
    }
}

/** Knot's own page in Notification access when the phone has one, else the list with Knot highlighted. */
internal fun openListenerSettings(context: android.content.Context) {
    val flat = android.content.ComponentName(context, KnotNotificationListener::class.java).flattenToString()
    val tries = listOf(
        KnotNotificationListener.settingsIntent(context),
        android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .putExtra(":settings:fragment_args_key", flat)
            .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", flat) }),
    )
    for (i in tries) {
        if (runCatching { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}
