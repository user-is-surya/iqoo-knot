package com.codefathers.knot.promise

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.codefathers.knot.KnotApp
import com.codefathers.knot.MainActivity
import com.codefathers.knot.R
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.fmtTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Live countdown: one knot pinned to the shade like a delivery tracker. A bar from the day it was
 * tied to the day it's due, the days left, and in the last 24 hours a ticking clock the system runs
 * itself. On Android 16+ it asks to be a Live Update (status chip, lock screen). One alarm a day
 * redraws it; nothing runs in between.
 */
object Countdown {
    private const val TAG = "Knot.Count"
    private const val CHANNEL = "countdown"
    private const val PREFS = "countdown"
    private const val KEY = "pinned"
    private const val BASE = 9_000_000
    const val ACTION_STOP = "com.codefathers.knot.COUNTDOWN_STOP"
    private const val DAY_MS = 86_400_000L

    /** What the notification shows, worked out without touching Android so it can be tested. */
    data class View(
        val text: String,
        /** Short status-bar chip: "4d", "Today", "Late". */
        val chip: String,
        /** 0..1000 along the bar. */
        val permille: Int,
        val late: Boolean,
        /** The system ticks a countdown to dueAt by itself (last 24 h of a timed due). */
        val ticking: Boolean,
    )

    fun canCount(k: Knot) = k.status == Status.Open && k.dueAt != null

    /** The moment the promise runs out: the due time, or the end of the due day. */
    fun deadline(k: Knot): Long {
        val due = k.dueAt!!
        return if (k.dueHasTime) due
        else localOf(due).toLocalDate().atTime(LocalTime.of(23, 59)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun view(k: Knot, now: Long = System.currentTimeMillis()): View {
        val due = localOf(k.dueAt!!)
        val today = localOf(now).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, due.toLocalDate())
        val end = deadline(k)
        val start = minOf(k.createdAt, end - 60_000L)
        val permille = (((now - start).toDouble() / (end - start)) * 1000).toInt().coerceIn(0, 1000)
        val late = now > end
        val day = due.toLocalDate().format(DAY)
        val at = if (k.dueHasTime) fmtTime(due.toLocalTime()) else null
        val text = when {
            late -> {
                val n = ChronoUnit.DAYS.between(due.toLocalDate(), today).coerceAtLeast(0)
                val howLate = if (n == 0L) "Late today" else "$n day${if (n == 1L) "" else "s"} late"
                if (k.direction == Direction.OwedToYou) "$howLate. Tap to follow up" else "$howLate · was due $day"
            }
            days == 0L -> if (at != null) "Due today at $at" else "Due today"
            days == 1L -> "Due tomorrow" + (at?.let { " at $it" } ?: "") + " · $day"
            else -> "$days days left · due $day" + (at?.let { ", $it" } ?: "")
        }
        val chip = when {
            late -> "Late"
            days <= 0L -> "Today"
            else -> "${days}d"
        }
        val ticking = k.dueHasTime && !late && end - now <= DAY_MS
        return View(text, chip, permille, late, ticking)
    }

    /** When to redraw next: the next midnight, or the start of the last 24 h, or the deadline. */
    fun nextRedraw(k: Knot, now: Long = System.currentTimeMillis()): Long {
        val zone = ZoneId.systemDefault()
        val midnight = localOf(now).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 60_000L
        val end = deadline(k)
        return listOf(midnight, end - DAY_MS, end + 1_000L).filter { it > now + 30_000L }.min()
    }

    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    // pinned knots

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun pinned(context: Context): Set<Long> =
        prefs(context).getStringSet(KEY, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
    fun isPinned(context: Context, id: Long) = id in pinned(context)
    private fun setPinned(context: Context, ids: Set<Long>) =
        prefs(context).edit().putStringSet(KEY, ids.map { it.toString() }.toSet()).apply()

    fun start(context: Context, k: Knot) {
        if (!canCount(k)) return
        setPinned(context, pinned(context) + k.id)
        refresh(context, k)
        com.codefathers.knot.lab.Lab.logAsync("countdown", k.id, k.title, "pinned")
    }

    fun stop(context: Context, id: Long) {
        if (!isPinned(context, id)) return
        setPinned(context, pinned(context) - id)
        cancel(context, id)
        Log.i(TAG, "stopped id=$id")
    }

    /** Takes the notification and its alarm away; the pin stays unless [stop] is called. */
    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
        NotificationManagerCompat.from(context).cancel(BASE + id.toInt())
    }

    /** Redraw one knot if it's pinned; drop the pin once it's untied. */
    fun refresh(context: Context, k: Knot) {
        if (!isPinned(context, k.id)) return
        if (!canCount(k)) { stop(context, k.id); return }
        post(context, k)
        val at = nextRedraw(k)
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC, at, pending(context, k.id))
    }

    /** After a reboot or update. */
    suspend fun restore(context: Context) {
        val repo = KnotApp.instance.repository
        for (id in pinned(context)) {
            val k = repo.get(id)
            if (k == null) stop(context, id) else refresh(context, k)
        }
    }

    private fun pending(context: Context, id: Long) = PendingIntent.getBroadcast(
        context, BASE + id.toInt(), Intent(context, CountdownReceiver::class.java).putExtra(Reminders.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun post(context: Context, k: Knot) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) { Log.w(TAG, "no notification permission"); return }
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Live countdown", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A knot you pinned, counting down to its due date"
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
        val v = view(k)
        val red = 0xFFC81E2C.toInt()
        val saffron = 0xFFF2A51A.toInt()
        val open = PendingIntent.getActivity(
            context, BASE + k.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(Reminders.EXTRA_ID, k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(what: String, receiver: Class<*>, code: Int) = PendingIntent.getBroadcast(
            context, BASE + k.id.toInt() * 10 + code,
            Intent(context, receiver).setAction(what).putExtra(Reminders.EXTRA_ID, k.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val style = NotificationCompat.ProgressStyle()
            .setStyledByProgress(false)
            .addProgressSegment(NotificationCompat.ProgressStyle.Segment(1000).setColor(if (v.late) red else saffron))
            .setProgress(v.permille)
            .setProgressTrackerIcon(IconCompat.createWithResource(context, R.drawable.ic_knot))
        val who = k.counterparty?.let { " · $it" } ?: ""
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setColor(if (v.late) red else saffron)
            .setContentTitle(k.title)
            .setContentText(v.text + who)
            .setStyle(style)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setShortCriticalText(v.chip)
            .setRequestPromotedOngoing(true)
            .setContentIntent(open)
            .addAction(0, if (k.direction == Direction.OwedToYou) "It came" else "Done", action(Reminders.ACTION_DONE, ReminderActionReceiver::class.java, 1))
            .addAction(0, "Stop countdown", action(ACTION_STOP, CountdownReceiver::class.java, 2))
        if (v.ticking) {
            b.setWhen(deadline(k)).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        } else {
            b.setShowWhen(false)
        }
        NotificationManagerCompat.from(context).notify(BASE + k.id.toInt(), b.build())
        val promoted = Build.VERSION.SDK_INT >= 36 && nm.canPostPromotedNotifications()
        Log.i(TAG, "posted id=${k.id} at=${v.permille} chip=${v.chip} ticking=${v.ticking} promotable=$promoted")
    }
}

private val countScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** The daily redraw alarm, and "Stop countdown". */
class CountdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        val done = goAsync()
        countScope.launch {
            try {
                if (intent.action == Countdown.ACTION_STOP) Countdown.stop(context, id)
                else KnotApp.instance.repository.get(id)?.let { Countdown.refresh(context, it) } ?: Countdown.stop(context, id)
            } finally { done.finish() }
        }
    }
}
