package com.codefathers.knot.act.place

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.codefathers.knot.KnotApp
import com.codefathers.knot.MainActivity
import com.codefathers.knot.R
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.promise.ReminderActionReceiver
import com.codefathers.knot.promise.Reminders
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.ui.components.dueLabel
import com.codefathers.knot.ui.components.rupees
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The right-place nudge: open Flipkart while a Flipkart refund is pending and a quiet note says
 * so. Event-driven only: Android tells [RightPlaceService] when one of the listed apps comes to
 * the front; the list is rebuilt when knots change. No polling, no timers, no wake locks.
 */
object RightPlace {
    private const val TAG = "Knot.Place"
    private const val CHANNEL = "right_place"
    private const val PREFS = "right_place"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var targets: Map<String, List<Long>> = emptyMap()
    @Volatile private var labels: Map<String, String> = emptyMap()

    fun serviceOn(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val me = ComponentName(context, RightPlaceService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }

    fun openSettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Knots or the switch changed: work out which apps to listen for and tell the service. */
    fun retarget(context: Context) {
        val service = RightPlaceService.instance ?: return
        scope.launch {
            val on = Features.current(context).contains(Feature.RightPlace)
            if (!on) { targets = emptyMap(); service.listenTo(emptySet()); return@launch }
            val apps = launcherApps(context)
            labels = apps.associate { it.pkg to it.label }
            val open = runCatching { KnotApp.instance.repository.recentOpen(300) }.getOrDefault(emptyList())
            targets = PlaceMatch.targets(open, apps, System.currentTimeMillis())
            service.listenTo(targets.keys)
            Log.i(TAG, "listening to ${targets.size} apps for ${targets.values.sumOf { it.size }} knots")
        }
    }

    /** An app came to the front. One quiet note at most, for its most urgent knot not nudged lately. */
    fun opened(context: Context, pkg: String) {
        val ids = targets[pkg] ?: return
        scope.launch {
            if (!Features.current(context).contains(Feature.RightPlace)) return@launch
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            for (id in ids) {
                if (prefs.getBoolean("mute_$id", false)) continue
                if (!PlaceMatch.mayNudge(prefs.getLong("at_$id", 0L).takeIf { it > 0 }, now)) continue
                val k = KnotApp.instance.repository.get(id)?.takeIf { PlaceMatch.relevant(it, now) } ?: continue
                prefs.edit().putLong("at_$id", now).apply()
                post(context, k, labels[pkg] ?: "this app")
                return@launch
            }
        }
    }

    private fun launcherApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0).map { AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString()) }.distinctBy { it.pkg }
    }

    private fun post(context: Context, k: Knot, appLabel: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Right place", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "A quiet note when you open the app one of your knots is about."
                    setShowBadge(false)
                },
            )
        }
        val due = k.dueAt?.let { dueLabel(it, k.dueHasTime).text }
        val line = listOfNotNull(k.amountPaise?.let(::rupees), due).joinToString(" · ")
        val open = PendingIntent.getActivity(
            context, 60_000 + k.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(Reminders.EXTRA_ID, k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val done = PendingIntent.getBroadcast(
            context, 61_000 + k.id.toInt(),
            Intent(context, ReminderActionReceiver::class.java).setAction(Reminders.ACTION_DONE).putExtra(Reminders.EXTRA_ID, k.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val mute = PendingIntent.getBroadcast(
            context, 62_000 + k.id.toInt(),
            Intent(context, RightPlaceMuteReceiver::class.java).putExtra(Reminders.EXTRA_ID, k.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_knot)
            .setContentTitle(k.title)
            .setContentText("You're in $appLabel" + if (line.isNotEmpty()) ". $line" else "")
            .setColor(0xFFC81E2C.toInt())
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60_000L)
            .setContentIntent(open)
            .addAction(0, if (k.direction == Direction.OwedToYou) "It came" else "Done", done)
            .addAction(0, "Not here", mute)
            .build()
        NotificationManagerCompat.from(context).notify(notificationId(k.id), n)
        com.codefathers.knot.lab.Lab.logAsync("right_place", k.id, k.title, "in $appLabel")
        Log.i(TAG, "nudged id=${k.id}")
    }

    fun notificationId(id: Long) = 60_000 + id.toInt()

    fun mute(context: Context, id: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("mute_$id", true).apply()
        NotificationManagerCompat.from(context).cancel(notificationId(id))
        com.codefathers.knot.lab.Lab.logAsync("right_place_muted", id, null, null)
        retarget(context)
    }

    /** Event types for the listener: app-to-front only, and none at all when nothing is listened for. */
    fun eventTypes(listening: Boolean) = if (listening) android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0

    internal fun info(base: AccessibilityServiceInfo, pkgs: Set<String>): AccessibilityServiceInfo = base.apply {
        eventTypes = eventTypes(pkgs.isNotEmpty())
        // an empty list would mean "every app": keep it pointed at Knot itself instead
        packageNames = if (pkgs.isEmpty()) arrayOf("com.codefathers.knot") else pkgs.toTypedArray()
    }
}

/** "Not here" on a nudge: never nudge for this knot again. */
class RightPlaceMuteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        if (id > 0) RightPlace.mute(context, id)
    }
}
