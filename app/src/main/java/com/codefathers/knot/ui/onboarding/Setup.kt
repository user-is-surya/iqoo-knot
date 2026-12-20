package com.codefathers.knot.ui.onboarding

import android.Manifest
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.work.WorkInfo
import com.codefathers.knot.capture.KnotTileService
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.ui.components.ButtonKind
import com.codefathers.knot.ui.components.KnotButton
import com.codefathers.knot.ui.components.KnotCard
import com.codefathers.knot.ui.components.KnotGlyph
import com.codefathers.knot.ui.components.KnotIcon
import com.codefathers.knot.ui.components.KnotIcons
import com.codefathers.knot.ui.components.SectionTitle
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.understand.llm.ModelDownload
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One extra thing to switch on, how to check it, and where in Settings to do it. */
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

    /** The extras, shown at the end of the guided setup. The main steps are in [SetupStep]. */
    fun steps(): List<Step> = listOfNotNull(
        Step(
            "background", "Keep reminders working in the background",
            if (isVivo()) "vivo and iQOO phones stop apps in the background. This keeps reminders and \"money is back\" on time."
            else "Some phones stop apps in the background. This keeps reminders and \"money is back\" on time.",
            if (isVivo()) "Tap Allow. Also allow Knot under Battery > Background power use." else "Tap Allow.",
            { backgroundOk(it) },
            { Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${it.packageName}")) },
            optional = !isVivo(),
            action = "Allow",
        ),
        Step(
            "say", "Say it from the lock screen",
            "Tap Say it to Knot in Quick Settings, even when locked. \"I owe Arjun 300 by Sunday\" becomes a knot.",
            if (Build.VERSION.SDK_INT >= 33) "Allow the mic, then tap Add." else "Allow the mic, then Quick Settings > edit (pencil) > drag Say it to Knot in.",
            { micOn(it) && com.codefathers.knot.capture.voice.SayTileService.isAdded(it) },
            { null }, // asked in-app
            optional = true,
            action = "Set up",
        ),
        if (isSamsung()) null else Step(
            "tile", "Add the Knot tile",
            "Pull down Quick Settings and tap Knot on any chat.",
            if (Build.VERSION.SDK_INT >= 33) "Tap Add, then confirm." else "Pull down Quick Settings > edit (pencil) > drag Knot in.",
            { KnotTileService.isAdded(it) },
            { null },
            optional = true,
            action = "Add",
        ),
        Step(
            "fill", "Knot Fill for forms",
            "Sign-up forms in any app fill from your Knot profile with one tap. Never passwords, OTPs, card or ID numbers.",
            "Pick Knot as the autofill service, then add your details in Settings > Knot Fill.",
            { com.codefathers.knot.ui.settings.fillIsOn(it) },
            { Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${it.packageName}")) },
            optional = true,
            action = "Turn on",
        ),
        Step(
            "textmenu", "Remember and Do in the text menu",
            "Select any text, then tap Remember or Do. Works in Chrome, Gmail and Messages.",
            if (isSamsung()) "Select some text > ⋮ > Manage apps > switch Knot on." else "It's there already. Select text and look in ⋮.",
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

    /** Every required step of the guided setup is on. */
    fun allRequiredDone(c: Context): Boolean = setupProgress(c).let { (done, total) -> done >= total }
}

private const val WELCOME = -1
private const val FINISH = -2

/**
 * One guided flow, one step per screen. Each step checks the real state again whenever the user
 * comes back from Settings, ticks, and moves on by itself.
 * [fromSettings]: skip the welcome and start at the first step that's still off.
 */
@Composable
fun SetupScreen(onDone: () -> Unit, fromSettings: Boolean = false) {
    val context = LocalContext.current
    val brand = remember { SetupSteps.brand() }
    val steps = SetupStep.entries

    // re-check on every return to the app, and once a second for in-app popups (tile, permissions)
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val states = remember(tick) { SetupSteps.states(context) }
    val restricted = remember(tick) { SetupSteps.likelyRestricted(context) }

    // which page: WELCOME, an index into steps, or FINISH
    var page by rememberSaveable {
        mutableIntStateOf(
            if (!fromSettings) WELCOME
            else SetupSteps.nextOpen(SetupSteps.states(context))?.let { steps.indexOf(it) } ?: FINISH,
        )
    }
    // steps the user tried here (tapped Turn on); only those auto-advance and show "you probably missed"
    val tried = remember { mutableStateMapOf<SetupStep, Boolean>() }
    var appInfoVisited by remember { mutableStateOf(false) }

    fun next() { page = if (page == WELCOME) 0 else if (page in 0 until steps.lastIndex) page + 1 else FINISH }
    fun back() { if (page == FINISH) page = steps.lastIndex else if (page > 0) page-- else if (page == 0 && !fromSettings) page = WELCOME else onDone() }
    BackHandler { back() }

    val scope = rememberCoroutineScope()
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (ok && !SetupSteps.exactAlarmsOn(context)) SetupSteps.open(context, listOf(SetupSteps.exactAlarmSettings(context)))
    }
    // the SMS switch only turns on with the real permission. If Android answered at once with no
    // popup (denied for good, or blocked as a restricted setting), go to App info instead.
    var smsAskedAt by remember { mutableStateOf(0L) }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scope.launch { Features.set(context, Feature.UntieSms, true); tick++ }
        else {
            tick++
            if (SetupSteps.noPopupShown(smsAskedAt, System.currentTimeMillis())) SetupSteps.open(context, listOf(SetupSteps.appInfo(context)))
        }
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok && Build.VERSION.SDK_INT >= 33) Setup.askForSayTile(context)
    }

    // auto-advance when a step the user just worked on turns on
    val current = steps.getOrNull(page)
    val currentDone = current?.let { states[it] } == true
    LaunchedEffect(page, currentDone) {
        if (current != null && currentDone && tried[current] == true) { delay(900); if (steps.getOrNull(page) == current) next() }
    }

    fun turnOn(s: SetupStep) {
        tried[s] = true
        when (s) {
            SetupStep.Reminders ->
                if (!SetupSteps.notificationsOn(context)) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else SetupSteps.open(context, listOf(SetupSteps.appNotificationSettings(context)))
                } else SetupSteps.open(context, listOf(SetupSteps.exactAlarmSettings(context)))
            SetupStep.Reader -> SetupSteps.open(context, SetupSteps.readerIntents(context, brand))
            SetupStep.HoldKey ->
                if (brand == PhoneBrand.Samsung) {
                    if (!Setup.assistantOn(context)) SetupSteps.open(context, SetupSteps.assistantIntents())
                    else SetupSteps.open(context, SetupSteps.sideKeyIntents())
                } else if (Build.VERSION.SDK_INT >= 33) Setup.askForTile(context)
                else SetupSteps.open(context, SetupSteps.assistantIntents())
            SetupStep.Untie ->
                if (!SetupSteps.smsOn(context)) { smsAskedAt = System.currentTimeMillis(); askSms.launch(Manifest.permission.RECEIVE_SMS) }
                else scope.launch { Features.set(context, Feature.UntieSms, true); tick++ }
            SetupStep.Model -> ModelConsent.start(context)
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().fillMaxSize()) {
            if (page >= 0) StepDots(steps.map { states[it] == true }, page, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp))
            AnimatedContent(
                targetState = page, label = "setup",
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.weight(1f),
            ) { p ->
                when (p) {
                    WELCOME -> Welcome(onStart = { next() }, onLater = onDone)
                    FINISH -> Finish(
                        brand, states,
                        onJump = { s -> page = steps.indexOf(s) },
                        onMic = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
                        onDone = onDone,
                    )
                    else -> {
                        val s = steps[p]
                        StepPage(
                            step = s, n = p + 1, total = steps.size, brand = brand,
                            done = states[s] == true, tried = tried[s] == true, restricted = restricted,
                            appInfoVisited = appInfoVisited, tick = tick,
                            onTurnOn = { turnOn(s) },
                            onAppInfo = { appInfoVisited = true; tried[s] = true; SetupSteps.open(context, listOf(SetupSteps.appInfo(context))) },
                            onExtra = { intents -> tried[s] = true; SetupSteps.open(context, intents) },
                            onNext = { next() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepDots(done: List<Boolean>, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        done.forEachIndexed { i, d ->
            val color by animateColorAsState(
                when {
                    d -> KnotColors.Untied
                    i == current -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                label = "dot$i",
            )
            Surface(color = color, shape = RoundedCornerShape(3.dp), modifier = Modifier.weight(1f).height(5.dp)) {}
        }
    }
}

@Composable
private fun PageBody(bottom: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 28.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = bottom)
    }
}

@Composable
private fun Welcome(onStart: () -> Unit, onLater: () -> Unit) {
    PageBody(bottom = {
        KnotButton("Start", onStart, modifier = Modifier.fillMaxWidth())
        KnotButton("Later", onLater, modifier = Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
    }) {
        KnotGlyph(MaterialTheme.colorScheme.primary, Modifier.size(64.dp))
        Text("Select. Remember. Do.", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Show Knot any message on your phone. It ties a knot for every promise in it, reminds you when it's due, " +
                "and unties it when it's kept. All of it on this phone.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text("Setup takes about a minute: ${SetupStep.entries.size} quick steps, one at a time.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StepPage(
    step: SetupStep, n: Int, total: Int, brand: PhoneBrand,
    done: Boolean, tried: Boolean, restricted: Boolean, appInfoVisited: Boolean,
    /** changes on every re-check, so the part ticks below are read again */
    @Suppress("UNUSED_PARAMETER") tick: Int,
    onTurnOn: () -> Unit, onAppInfo: () -> Unit, onExtra: (List<Intent>) -> Unit, onNext: () -> Unit,
) {
    val context = LocalContext.current
    val copy = SetupSteps.copy(step, brand)
    val needsRestricted = restricted && !done && step == SetupStep.Reader
    val progress by remember { ModelDownload.progress(context) }.collectAsState(initial = null)
    val downloading = step == SetupStep.Model && (progress?.state == WorkInfo.State.RUNNING || progress?.state == WorkInfo.State.ENQUEUED)

    PageBody(bottom = {
        when {
            done -> KnotButton(if (n == total) "Finish" else "Next", onNext, modifier = Modifier.fillMaxWidth())
            step == SetupStep.Model -> KnotButton(
                if (downloading) "Continue, it keeps downloading" else "Skip for now", onNext,
                modifier = Modifier.fillMaxWidth(), kind = if (downloading) ButtonKind.Primary else ButtonKind.Quiet,
            )
            needsRestricted -> {
                KnotButton("1. Open App info", onAppInfo, modifier = Modifier.fillMaxWidth(), kind = if (appInfoVisited) ButtonKind.Secondary else ButtonKind.Primary)
                Spacer(Modifier.height(4.dp))
                KnotButton("2. Turn on Knot reader", onTurnOn, modifier = Modifier.fillMaxWidth(), kind = if (appInfoVisited) ButtonKind.Primary else ButtonKind.Secondary)
                KnotButton("Skip", onNext, modifier = Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
            }
            else -> {
                KnotButton(primaryLabel(step, brand, context), onTurnOn, modifier = Modifier.fillMaxWidth())
                KnotButton(if (step.required) "Skip" else "Not now", onNext, modifier = Modifier.fillMaxWidth(), kind = ButtonKind.Quiet)
            }
        }
    }) {
        Text("Step $n of $total" + if (!step.required) ", optional" else "", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(copy.title, style = MaterialTheme.typography.headlineMedium)
        Text(copy.why, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (done) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Tick(true)
                Spacer(Modifier.width(10.dp))
                Text("Done", style = MaterialTheme.typography.titleMedium, color = KnotColors.Untied)
            }
            if (step == SetupStep.HoldKey && brand != PhoneBrand.Samsung && SetupSteps.tileOn(context)) Hint(SetupSteps.TILE_WHERE)
            return@PageBody
        }

        // the taps to make on the page the button opens, so nobody has to hunt for them
        val taps = SetupSteps.howTo(step, brand)
        if (taps.isNotEmpty() && !needsRestricted && !(step == SetupStep.HoldKey && Setup.assistantOn(context))) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text("On the next page:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                taps.forEachIndexed { i, line -> NumberedLine(i + 1, line) }
            }
        }

        // the parts of a step, ticked one by one
        when (step) {
            SetupStep.Reminders -> {
                Part(SetupSteps.notificationsOn(context), "Notifications")
                if (Build.VERSION.SDK_INT >= 31) Part(SetupSteps.exactAlarmsOn(context), "Alarms and reminders, so they arrive on time")
            }
            SetupStep.HoldKey -> if (brand == PhoneBrand.Samsung) {
                Part(Setup.assistantOn(context), "Knot is the digital assistant app")
                Part(Setup.sideKeyOn(context) != false, "Side key press and hold opens the digital assistant")
                if (Setup.assistantOn(context)) {
                    KnotButton("Open side key settings", { onExtra(SetupSteps.sideKeyIntents()) }, kind = ButtonKind.Quiet)
                }
            } else {
                if (Build.VERSION.SDK_INT < 33) Text(SetupSteps.missedHint(step, brand, false), style = MaterialTheme.typography.bodyMedium)
                KnotButton("Or make Knot the digital assistant", { onExtra(SetupSteps.assistantIntents()) }, kind = ButtonKind.Quiet)
            }
            SetupStep.Untie -> {
                Part(SetupSteps.smsOn(context), "Credit SMS")
                Part(com.codefathers.knot.capture.spot.KnotNotificationListener.allowed(context), "Bank and UPI app notifications (if your bank doesn't send SMS)")
                KnotButton("Allow notification access", { onExtra(SetupSteps.notificationAccessIntents(context)) }, kind = ButtonKind.Quiet)
            }
            SetupStep.Model -> ModelCard()
            SetupStep.Reader -> if (needsRestricted) {
                Hint(
                    "Knot came from outside the Play Store, so Android greys this switch out at first. " +
                        "In App info, tap ⋮ at the top right, then Allow restricted settings. Then come back and tap Turn on Knot reader.",
                )
            }
        }

        if (tried && !done && step != SetupStep.Model) {
            Hint("Still off. " + SetupSteps.missedHint(step, brand, restricted))
            when {
                step == SetupStep.Reminders && !SetupSteps.notificationsOn(context) ->
                    KnotButton("Open notification settings", { onExtra(listOf(SetupSteps.appNotificationSettings(context))) }, kind = ButtonKind.Quiet)
                (step == SetupStep.Reader && !needsRestricted) || step == SetupStep.Untie ->
                    KnotButton("Greyed out? Allow restricted settings", onAppInfo, kind = ButtonKind.Quiet)
            }
        }
    }
}

private fun primaryLabel(step: SetupStep, brand: PhoneBrand, c: Context): String = when (step) {
    SetupStep.Reminders -> if (SetupSteps.notificationsOn(c)) "Allow on-time alarms" else "Turn on"
    SetupStep.HoldKey -> when {
        brand != PhoneBrand.Samsung -> if (Build.VERSION.SDK_INT >= 33) "Add tile" else "Make Knot the assistant"
        Setup.assistantOn(c) -> "Set the side key"
        else -> "Pick Knot as assistant"
    }
    else -> SetupSteps.copy(step, brand).button
}

@Composable
private fun Part(on: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Tick(on)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun NumberedLine(n: Int, line: String) {
    Row(verticalAlignment = Alignment.Top) {
        Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape, modifier = Modifier.size(24.dp)) {
            Box(contentAlignment = Alignment.Center) { Text("$n", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium) }
        }
        Spacer(Modifier.width(10.dp))
        Text(line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(top = 2.dp))
    }
}

@Composable
private fun Tick(on: Boolean) {
    val color by animateColorAsState(if (on) KnotColors.Untied else MaterialTheme.colorScheme.outlineVariant, label = "tick")
    Surface(color = color, shape = CircleShape, modifier = Modifier.size(24.dp)) {
        Box(contentAlignment = Alignment.Center) {
            if (on) KnotIcon(KnotIcons.Check, "Done", tint = Color.White, size = 16.dp)
        }
    }
}

@Composable
private fun Hint(text: String) {
    KnotCard(tone = MaterialTheme.colorScheme.secondaryContainer) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
private fun Finish(
    brand: PhoneBrand, states: Map<SetupStep, Boolean>,
    onJump: (SetupStep) -> Unit, onMic: () -> Unit, onDone: () -> Unit,
) {
    val context = LocalContext.current
    val left = SetupStep.entries.filter { it.required && states[it] != true }
    PageBody(bottom = { KnotButton(if (left.isEmpty()) "Start using Knot" else "Open Knot, finish later", onDone, modifier = Modifier.fillMaxWidth()) }) {
        KnotGlyph(if (left.isEmpty()) KnotColors.Untied else MaterialTheme.colorScheme.primary, Modifier.size(56.dp))
        Text(if (left.isEmpty()) "You're set" else "Almost set", style = MaterialTheme.typography.headlineLarge)
        SectionTitle("Tie your first knot")
        SetupSteps.firstKnot(brand).forEachIndexed { i, line -> NumberedLine(i + 1, line) }
        if (left.isNotEmpty()) {
            SectionTitle("Still off")
            left.forEach { s ->
                KnotCard(onClick = { onJump(s) }) {
                    Text(SetupSteps.copy(s, brand).title, style = MaterialTheme.typography.titleMedium)
                    Text("Tap to set it up", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (states[SetupStep.Untie] != true) {
            KnotCard(onClick = { onJump(SetupStep.Untie) }) {
                Text(SetupSteps.copy(SetupStep.Untie, brand).title + " (optional)", style = MaterialTheme.typography.titleMedium)
                Text("Tap to set it up", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        var t by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(1500); t++ } }
        val extras = remember(t) { Setup.steps().map { it to it.done(context) }.filter { it.second != true } }
        // the extras stay folded so the finish page is about the first knot, not more switches
        var showMore by rememberSaveable { mutableStateOf(false) }
        if (extras.isNotEmpty()) KnotButton(
            if (showMore) "Hide the extras" else "More you can turn on (${extras.size}, optional)",
            { showMore = !showMore }, kind = ButtonKind.Quiet,
        )
        if (showMore) extras.forEach { (s, done) ->
            ExtraCard(s, done) {
                if (s.key == "tile" && Build.VERSION.SDK_INT >= 33) Setup.askForTile(context)
                else if (s.key == "say") {
                    if (!Setup.micOn(context)) onMic() else if (Build.VERSION.SDK_INT >= 33) Setup.askForSayTile(context)
                } else s.open(context)?.let { SetupSteps.open(context, listOf(it)) }
            }
        }
    }
}

@Composable
private fun ExtraCard(s: Step, done: Boolean?, onFix: () -> Unit) {
    KnotCard {
        Text(s.title, style = MaterialTheme.typography.titleMedium)
        Text(s.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (done != true) {
            Text(s.how, style = MaterialTheme.typography.bodySmall)
            val canTap = !(s.key == "tile" && Build.VERSION.SDK_INT < 33) && !(s.key == "textmenu" && !Build.MANUFACTURER.equals("samsung", true))
            if (canTap) KnotButton(s.action, onFix, kind = ButtonKind.Secondary, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
