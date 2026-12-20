package com.codefathers.knot.ui.onboarding

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.codefathers.knot.capture.KnotTileService
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.capture.spot.KnotNotificationListener
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.understand.llm.ModelDownload

/** Phone families that need different words and a different "hold to Knot" route. */
enum class PhoneBrand { Samsung, Vivo, Other }

/** The guided setup, most important first. */
enum class SetupStep(val required: Boolean) {
    Reminders(true),
    Reader(true),
    HoldKey(true),
    Untie(false),
    Model(true),
}

/** (done, total) over the required steps, for the home screen's "2 of 4 set up". */
fun setupProgress(context: Context): Pair<Int, Int> {
    val required = SetupStep.entries.filter { it.required }
    return SetupSteps.count(required.map { SetupSteps.isDone(context, it) }) to required.size
}

object SetupSteps {
    fun brandOf(manufacturer: String?): PhoneBrand = when (manufacturer?.trim()?.lowercase()) {
        "samsung" -> PhoneBrand.Samsung
        "vivo", "iqoo" -> PhoneBrand.Vivo
        else -> PhoneBrand.Other
    }

    fun brand(): PhoneBrand = brandOf(Build.MANUFACTURER)

    fun count(done: List<Boolean>) = done.count { it }

    /** The first step that isn't done and wasn't skipped, or null when there is none. */
    fun nextOpen(states: Map<SetupStep, Boolean>, skipped: Set<SetupStep> = emptySet()): SetupStep? =
        SetupStep.entries.firstOrNull { states[it] != true && it !in skipped }

    // ---- real state checks ----

    fun notificationsOn(c: Context): Boolean =
        NotificationManagerCompat.from(c).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun exactAlarmsOn(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun smsOn(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    fun tileOn(c: Context): Boolean = KnotTileService.isAdded(c)

    fun holdKeyOn(c: Context): Boolean = when (brand()) {
        PhoneBrand.Samsung -> Setup.assistantOn(c) && Setup.sideKeyOn(c) != false
        else -> tileOn(c) || Setup.assistantOn(c)
    }

    fun untieOn(c: Context): Boolean =
        Features.isOn(Feature.UntieSms) && (smsOn(c) || KnotNotificationListener.allowed(c))

    fun modelOn(c: Context): Boolean = runCatching { ModelDownload.missing(c).isEmpty() }.getOrDefault(false)

    fun isDone(c: Context, s: SetupStep): Boolean = runCatching {
        when (s) {
            SetupStep.Reminders -> notificationsOn(c) && exactAlarmsOn(c)
            SetupStep.Reader -> Setup.readerOn(c)
            SetupStep.HoldKey -> holdKeyOn(c)
            SetupStep.Untie -> untieOn(c)
            SetupStep.Model -> modelOn(c)
        }
    }.getOrDefault(false)

    fun states(c: Context): Map<SetupStep, Boolean> = SetupStep.entries.associateWith { isDone(c, it) }

    // ---- "Restricted setting" (Android 13+ sideloads) ----

    /**
     * Android 13+ greys out accessibility and notification access for apps installed from a file
     * until the user taps App info > ⋮ > Allow restricted settings. The app op says so on 13 and 14;
     * later versions keep it elsewhere, so we also look at how the app was installed.
     */
    fun restrictedFrom(sdk: Int, opMode: Int?, packageSource: Int?): Boolean {
        if (sdk < 33) return false
        if (opMode == AppOpsManager.MODE_ERRORED || opMode == AppOpsManager.MODE_IGNORED) return true
        if (opMode == AppOpsManager.MODE_ALLOWED) return false
        return packageSource == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE ||
            packageSource == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
    }

    fun likelyRestricted(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val op = runCatching {
            c.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow("android:access_restricted_settings", c.applicationInfo.uid, c.packageName)
        }.getOrNull()
        val source = runCatching { c.packageManager.getInstallSourceInfo(c.packageName).packageSource }.getOrNull()
        return restrictedFrom(Build.VERSION.SDK_INT, op, source)
    }

    // ---- where each "Turn on" goes, best page first ----

    fun appInfo(c: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))

    fun appNotificationSettings(c: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)

    fun exactAlarmSettings(c: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}")) else null

    /**
     * Samsung (One UI 9) "opens" the details page but lands on the Settings home page, so there the
     * Accessibility page comes first (it always opens) and [howTo] says the 2 taps from there.
     * Other phones go straight to Knot's own switch when they can.
     */
    fun readerIntents(c: Context, brand: PhoneBrand = brand()): List<Intent> {
        val name = ComponentName(c, KnotReaderService::class.java).flattenToString()
        val details = if (Build.VERSION.SDK_INT >= 33)
            Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, name) else null
        // the list page, scrolled to and highlighting Knot where the phone supports it
        val list = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .putExtra(":settings:fragment_args_key", name)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", name) })
        return if (brand == PhoneBrand.Samsung) listOf(list) else listOfNotNull(details, list)
    }

    /**
     * A permission request that came back in under half a second never showed a popup: Android
     * refused on its own (denied twice before, or a restricted setting).
     */
    fun noPopupShown(askedAt: Long, answeredAt: Long): Boolean = askedAt > 0 && answeredAt - askedAt in 0..500

    fun assistantIntents(): List<Intent> = listOf(
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
    )

    fun sideKeyIntents(): List<Intent> = listOf(
        Intent("com.samsung.android.intent.action.SIDE_KEY_LONG_PRESS_SETTINGS"),
        Intent(Settings.ACTION_SETTINGS),
    )

    fun notificationAccessIntents(c: Context): List<Intent> =
        listOf(KnotNotificationListener.settingsIntent(c), Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    /** Opens the first page this phone has. False if none opened. */
    fun open(c: Context, intents: List<Intent?>): Boolean {
        for (i in intents.filterNotNull()) {
            val ok = runCatching { c.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) return true
        }
        return runCatching { c.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    // ---- words ----

    data class Copy(val title: String, val why: String, val button: String)

    fun copy(step: SetupStep, brand: PhoneBrand): Copy = when (step) {
        SetupStep.Reminders -> Copy(
            "Reminders on time",
            "So Knot can remind you before a promise is due, and tell you when money comes back.",
            "Turn on",
        )
        SetupStep.Reader -> Copy(
            "Let Knot read the screen",
            "Knot reads a chat only when you ask it to, so it can find the promises in it. Never password fields, nothing leaves the phone.",
            "Turn on",
        )
        SetupStep.HoldKey -> when (brand) {
            PhoneBrand.Samsung -> Copy(
                "Hold the side key for Knot",
                "Then on any chat, even WhatsApp, press and hold the side key and Knot reads it.",
                "Pick Knot as assistant",
            )
            else -> Copy(
                "Add the Knot tile",
                "Then on any chat, even WhatsApp, pull down Quick Settings and tap Knot to read it.",
                "Add tile",
            )
        }
        SetupStep.Untie -> Copy(
            "Untie when money comes back",
            "When a credit SMS matches money you're owed, Knot marks it paid. Bank messages are only checked for the amount, never saved.",
            "Turn on",
        )
        SetupStep.Model -> Copy(
            "Get Knot's on-phone AI",
            "It reads messages in any language and finds what matters. It's one big download, once (Wi-Fi is best), then it works offline.",
            "Download on Wi-Fi",
        )
    }

    /** The one thing people usually miss, shown when they come back and it's still off. */
    fun missedHint(step: SetupStep, brand: PhoneBrand, restricted: Boolean, sdk: Int = Build.VERSION.SDK_INT): String = when (step) {
        SetupStep.Reminders -> "Tap Allow on the popup. If no popup showed, open notification settings and switch them on."
        SetupStep.Reader ->
            if (restricted) "The switch is greyed out because Knot came from outside the Play Store. Allow restricted settings first (below), then try again."
            else when (brand) {
                PhoneBrand.Samsung -> "On the Accessibility page, tap Installed apps, then Knot screen reading. Switch it on, then tap Allow."
                else -> "Tap Knot screen reading (it may be under Installed apps or Downloaded apps), switch it on, then tap Allow."
            }
        SetupStep.HoldKey -> when (brand) {
            PhoneBrand.Samsung -> "Tap Digital assistant app, then Knot, then Change. Then in side key settings, set Press and hold to Digital assistant."
            else ->
                if (sdk >= 33) "Tap Add tile on the popup. Or pull down Quick Settings, tap the pencil and drag Knot in."
                else "Pull down Quick Settings, tap the pencil (edit) and drag Knot into your tiles."
        }
        SetupStep.Untie ->
            if (restricted) "Notification access is greyed out for apps from outside the Play Store. Allow restricted settings first (below)."
            else "Tap Allow on the SMS popup. If your bank sends app notifications instead, also allow notification access."
        SetupStep.Model -> "Connect to Wi-Fi and tap Download on Wi-Fi, or use mobile data. Keep Knot open for the first minute."
    }

    /** The taps to make on the page the button opens, shown before the user goes there. Empty when the page says it all. */
    fun howTo(step: SetupStep, brand: PhoneBrand): List<String> = when (step) {
        SetupStep.Reader -> when (brand) {
            PhoneBrand.Samsung -> listOf("Tap Installed apps", "Tap Knot screen reading", "Switch it on, then tap Allow")
            else -> listOf("Find Knot screen reading (maybe under Installed or Downloaded apps)", "Switch it on, then tap Allow")
        }
        SetupStep.HoldKey -> when (brand) {
            PhoneBrand.Samsung -> listOf("Tap Digital assistant app", "Tap Knot, then Change", "Come back here for the side key")
            else -> emptyList()
        }
        else -> emptyList()
    }

    /** One UI and others put a new tile at the very end of Quick Settings, where nobody looks. */
    const val TILE_WHERE = "The Knot tile is at the end of Quick Settings. Pull down twice, tap the pencil and drag it up to the first page."

    /** How to tie the first knot, in this phone's words. */
    fun firstKnot(brand: PhoneBrand): List<String> = listOf(
        "Open a chat or message with a promise in it, like a refund or a bill.",
        when (brand) {
            PhoneBrand.Samsung -> "Press and hold the side key. Or select the text, tap ⋮, then Remember."
            else -> "Pull down Quick Settings and tap Knot. Or select the text and tap Remember."
        },
        "Check what Knot found and tap Tie it. It shows up on your home screen with its date.",
    )
}
