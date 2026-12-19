package com.codefathers.knot.ui.onboarding

import android.Manifest
import android.app.AlarmManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.codefathers.knot.capture.KnotTileService
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.understand.llm.Gemma
import kotlinx.coroutines.delay

/** One thing to switch on, how to check it, and where in Settings to do it. */
data class Step(
    val key: String,
    val title: String,
    val why: String,
    val how: String,
    /** null = we can't check it on this phone */
    val done: (Context) -> Boolean?,
    val open: (Context) -> Intent?,
    val optional: Boolean = false,
    /** The button's word. */
    val action: String = "Open settings",
)

object Setup {
    private fun isSamsung() = Build.MANUFACTURER.equals("samsung", true)

    /** vivo and iQOO (OriginOS): the side key may only offer their own assistant, and background apps get stopped. */
    fun isVivo() = Build.MANUFACTURER.equals("vivo", true) || Build.MANUFACTURER.equals("iqoo", true)

    fun backgroundOk(c: Context): Boolean = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    // the settings string keeps listing the service after an update or force stop even though Android
    // no longer runs it; the accessibility manager's list only has services that are really bound
    fun readerOn(c: Context): Boolean = KnotReaderService.active != null || runCatching {
        c.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo?.serviceInfo?.packageName == c.packageName }
    }.getOrDefault(false)

    fun assistantOn(c: Context): Boolean = runCatching {
        c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }.getOrDefault(false) || (Settings.Secure.getString(c.contentResolver, "assistant") ?: "").startsWith(c.packageName)

    /** Samsung keeps the side key's long-press choice in a readable setting; other phones don't say. */
    fun sideKeyOn(c: Context): Boolean? {
        val item = Settings.Global.getString(c.contentResolver, "function_key_config_longpress_selected_item") ?: return null
        return item.contains("assist", true) || item.contains("ai_agent", true)
    }

    fun steps(): List<Step> = listOf(
        Step(
            "assistant", "Make Knot your assistant",
            "So holding the side key opens Knot over any app, even WhatsApp.",
            "Pick Knot under Digital assistant app (or Device assistance app).",
            { assistantOn(it) },
            { Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) },
        ),
        Step(
            "sidekey", "Hold the side key for Knot",
            "Press and hold the side key: Knot reads what's on screen.",
            when {
                isSamsung() -> "Press and hold → Digital assistant."
                isVivo() -> "In Settings, find the power key's press-and-hold option and pick the digital assistant. If it only offers Jovi, use the Knot tile instead."
                else -> "Set the power or side key's long press to the assistant."
            },
            { sideKeyOn(it) },
            { if (isSamsung()) Intent("com.samsung.android.intent.action.SIDE_KEY_LONG_PRESS_SETTINGS") else Intent(Settings.ACTION_SETTINGS) },
        ),
        Step(
            "tile", "Add the Knot tile",
            "Pull down Quick Settings and tap Knot: the same as holding the side key, on any phone.",
            if (Build.VERSION.SDK_INT >= 33) "Tap Add, then confirm." else "Pull down Quick Settings → edit (pencil) → drag Knot in.",
            { KnotTileService.isAdded(it) },
            { null }, // asked in-app on Android 13+
            optional = !isVivo(),
            action = "Add",
        ),
        Step(
            "reader", "Let Knot read the screen when you ask",
            "Your phone doesn't give assistants the screen text, so Knot reads it itself, only at the moment you hold the key. Never password fields.",
            "Installed apps → Knot screen reading → On. If it's greyed out: App info → ⋮ → Allow restricted settings.",
            { readerOn(it) },
            {
                if (Build.VERSION.SDK_INT >= 33) Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(it, KnotReaderService::class.java).flattenToString())
                else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            },
        ),
        Step(
            "notify", "Reminders",
            "So Knot can remind you before a promise is due, and tell you when money comes back.",
            "Allow notifications.",
            { Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(it, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED },
            { null }, // asked in-app
        ),
        Step(
            "alarms", "On-time reminders",
            "Without this, Android may deliver a reminder a few minutes late.",
            "Allow alarms and reminders for Knot.",
            { Build.VERSION.SDK_INT < 31 || it.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() },
            { if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${it.packageName}")) else null },
        ),
        Step(
            "background", "Keep reminders working in the background",
            if (isVivo()) "vivo and iQOO phones stop apps in the background. This keeps reminders and \"money is back\" matching on time."
            else "Some phones stop apps in the background. This keeps reminders and \"money is back\" matching on time.",
            if (isVivo()) "Tap Allow. Also allow Knot under Battery → background power use." else "Tap Allow.",
            { backgroundOk(it) },
            { Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${it.packageName}")) },
            optional = !isVivo(),
            action = "Allow",
        ),
        Step(
            "say", "Say it from the lock screen",
            "Pull down Quick Settings, even on the lock screen, and tap Say it to Knot. \"I owe Arjun 300 by Sunday\" becomes a knot without unlocking.",
            if (Build.VERSION.SDK_INT >= 33) "Allow the mic, then tap Add." else "Allow the mic, then Quick Settings → edit (pencil) → drag Say it to Knot in.",
            { micOn(it) && com.codefathers.knot.capture.voice.SayTileService.isAdded(it) },
            { null }, // asked in-app
            optional = true,
            action = "Set up",
        ),
        Step(
            "fill", "Knot Fill for forms",
            "Sign-up forms in any app fill from your Knot profile with one tap. Never passwords, OTPs, card or ID numbers.",
            "Pick Knot as the autofill service, then add your details in Settings → Knot Fill.",
            { com.codefathers.knot.ui.settings.fillIsOn(it) },
            { Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${it.packageName}")) },
            optional = true,
            action = "Turn on",
        ),
        Step(
            "textmenu", "Remember and Do in the text menu",
            "Select any text → Remember or Do. Works in Chrome, Gmail and Messages.",
            if (isSamsung()) "Select some text → ⋮ → Manage apps → switch Knot on." else "It's there already. Select text and look in ⋮.",
            { null },
            {
                if (isSamsung()) Intent(Intent.ACTION_MAIN).setComponent(ComponentName("com.android.settings", "com.samsung.android.settings.display.SecProcessTextManageAppsFragment"))
                else null
            },
            optional = true,
        ),
    )

    /** Android 13+: the system asks "Add Knot to Quick Settings?" in one tap. */
    @androidx.annotation.RequiresApi(33)
    fun askForTile(c: Context) {
        val sbm = c.getSystemService(android.app.StatusBarManager::class.java) ?: return
        sbm.requestAddTileService(
            ComponentName(c, KnotTileService::class.java), "Knot",
            android.graphics.drawable.Icon.createWithResource(c, com.codefathers.knot.R.drawable.ic_knot),
            c.mainExecutor,
        ) { result ->
            if (result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            ) KnotTileService.markAdded(c, true)
        }
    }

    fun micOn(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Android 13+: "Add Say it to Knot to Quick Settings?" */
    @androidx.annotation.RequiresApi(33)
    fun askForSayTile(c: Context) {
        val sbm = c.getSystemService(android.app.StatusBarManager::class.java) ?: return
        sbm.requestAddTileService(
            ComponentName(c, com.codefathers.knot.capture.voice.SayTileService::class.java), "Say it to Knot",
            android.graphics.drawable.Icon.createWithResource(c, com.codefathers.knot.R.drawable.ic_knot),
            c.mainExecutor,
        ) { result ->
            if (result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
            ) com.codefathers.knot.capture.voice.SayTileService.markAdded(c, true)
        }
    }

    fun allRequiredDone(c: Context) = steps().filter { !it.optional }.all { it.done(c) != false }
}

@Composable
fun SetupScreen(onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val context = LocalContext.current
    val steps = Setup.steps()
    // re-check every second: the user comes back from Settings and the tick should already be there
    val state by produceState(steps.map { it.done(context) }) { while (true) { value = steps.map { it.done(context) }; delay(1000) } }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok && Build.VERSION.SDK_INT >= 33) Setup.askForSayTile(context)
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                // what Knot is, in one screen: the mark, the tagline, and the three moves
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    com.codefathers.knot.ui.components.KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(56.dp))
                    Text("Select. Remember. Do.", style = MaterialTheme.typography.headlineLarge)
                    Text(
                        "Pick text in any app, or hold the side key on a chat. Knot ties a knot for every promise in it, " +
                            "reminds you when it's due, and unties it when the money comes back. All of it on this phone.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    com.codefathers.knot.ui.components.SectionTitle("Set up, one step at a time")
                }
            }
            val next = state.indexOfFirst { it == false }
            items(steps.indices.toList(), key = { steps[it].key }) { i ->
                val s = steps[i]
                StepCard(i + 1, s, state[i], isNext = i == next) {
                    if (s.key == "notify" && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else if (s.key == "tile" && Build.VERSION.SDK_INT >= 33) Setup.askForTile(context)
                    else if (s.key == "say") {
                        if (!Setup.micOn(context)) askMic.launch(Manifest.permission.RECORD_AUDIO)
                        else if (Build.VERSION.SDK_INT >= 33) Setup.askForSayTile(context)
                    }
                    else s.open(context)?.let { intent ->
                        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    }
                }
            }
            item { ModelCard() }
            item {
                val ready = steps.indices.filter { !steps[it].optional }.all { state[it] != false }
                com.codefathers.knot.ui.components.KnotButton(
                    if (ready) "All set. Open my knots" else "Finish later", onDone,
                    modifier = Modifier.fillMaxWidth(),
                    kind = if (ready) com.codefathers.knot.ui.components.ButtonKind.Primary else com.codefathers.knot.ui.components.ButtonKind.Secondary,
                )
            }
        }
    }
}

@Composable
private fun StepCard(n: Int, s: Step, done: Boolean?, isNext: Boolean, onFix: () -> Unit) {
    val dot by animateColorAsState(
        when (done) { true -> KnotColors.Untied; false -> MaterialTheme.colorScheme.primary; null -> MaterialTheme.colorScheme.outline },
        label = "dot",
    )
    com.codefathers.knot.ui.components.KnotCard(padding = 0.dp) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                Surface(color = dot, shape = CircleShape, modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        if (done == true) com.codefathers.knot.ui.components.KnotIcon(com.codefathers.knot.ui.components.KnotIcons.Check, "Done", tint = Color.White, size = 18.dp)
                        else Text("$n", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.title + if (s.optional) "  (optional)" else "", style = MaterialTheme.typography.titleMedium)
                Text(s.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (done != true) {
                    Text(s.how, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        val kind = if (isNext) com.codefathers.knot.ui.components.ButtonKind.Primary else com.codefathers.knot.ui.components.ButtonKind.Secondary
                        if (s.key == "notify") com.codefathers.knot.ui.components.KnotButton("Allow", onFix, kind = kind)
                        else if (s.key == "tile" && Build.VERSION.SDK_INT < 33) Unit
                        else com.codefathers.knot.ui.components.KnotButton(s.action, onFix, kind = kind)
                    }
                } else {
                    Text("Done", style = MaterialTheme.typography.labelMedium, color = KnotColors.Untied)
                }
            }
        }
    }
}
