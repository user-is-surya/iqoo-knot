package com.codefathers.knot.promise

import com.codefathers.knot.settings.Features
import com.codefathers.knot.settings.Feature
import android.Manifest
import android.app.AlarmManager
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
import com.codefathers.knot.KnotApp
import com.codefathers.knot.MainActivity
import com.codefathers.knot.R
import com.codefathers.knot.knots.CardType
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

/**
 * Due reminders. One exact alarm per knot: 30 minutes before a timed due, or 9 AM on the day
 * for a date-only one. No background work: the alarm wakes us, we post, we're done.
 */
object Reminders {
    private const val TAG = "Knot.Remind"
    const val CHANNEL = "due"
    const val EXTRA_ID = "knot.id"
    private const val LEAD_MS = 30 * 60_000L
    /** Kinds worth a reminder even when nobody owes anything. */
    private val TIMED = setOf(CardType.Event, CardType.Travel, CardType.Poll, CardType.Bill, CardType.Renewal)

    /** When to remind for this knot, or null if there's nothing to remind about. */
    fun whenFor(k: Knot, now: Long = System.currentTimeMillis()): Long? {
        if (k.status != Status.Open) return null
        if (k.direction == Direction.None && k.type !in TIMED) return null
        k.snoozedUntil?.let { if (it > now) return it }
        val due = k.dueAt ?: return null
        if (k.type == CardType.Renewal && Features.isOn(Feature.TrialGuard)) {
            // two days early, at 10 AM: time to cancel before the money goes
            val early = localOf(due).toLocalDate().minusDays(2).atTime(LocalTime.of(10, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (early > now) return early
        }
        val at = if (k.dueHasTime) {
            (due - LEAD_MS).takeIf { it > now } ?: due
        } else {
            localOf(due).toLocalDate().atTime(LocalTime.of(9, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        if (at > now) return at
        // late: nudge on the ladder (1, 3 and 7 days after), only for promises made to the user
        if (k.direction != Direction.OwedToYou) return null
        val day = localOf(due).toLocalDate()
        return listOf(1L, 3L, 7L).map { day.plusDays(it).atTime(LocalTime.of(10, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            .firstOrNull { it > now }
    }

    fun schedule(context: Context, k: Knot) {
        val am = context.getSystemService(AlarmManager::class.java)
        DayPass.schedule(context, k)
        Countdown.refresh(context, k)
        LeaveBy.schedule(context, k)
        val pi = pending(context, k.id)
        val at = whenFor(k)
        if (at == null) {
            am.cancel(pi)
            return
        }
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
        Log.i(TAG, "scheduled id=${k.id} in_min=${(at - System.currentTimeMillis()) / 60_000}")
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
        NotificationManagerCompat.from(context).cancel(id.toInt())
        DayPass.cancel(context, id)
        Countdown.cancel(context, id)
        LeaveBy.cancel(context, id)
    }

    /** After a reboot or an app update, alarms are gone: set them again. */
    suspend fun rescheduleAll(context: Context) {
        val list = KnotApp.instance.repository.openWithDue()
        list.forEach { schedule(context, it) }
        Countdown.restore(context)
        com.codefathers.knot.settings.FeatureHooks.restore(context)
        Log.i(TAG, "rescheduled ${list.size}")
    }

    private fun pending(context: Context, id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, id.toInt(),
            Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Due and late knots", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "When something you tied is due"
                },
            )
        }
    }

    fun post(context: Context, k: Knot) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "no notification permission")
            return
        }
        ensureChannel(context)
        val due = k.dueAt?.let { localOf(it) }
        val late = FollowUp.daysLate(k)?.takeIf { it > 0 }
        val whenText = when {
            late != null -> "$late day${if (late == 1L) "" else "s"} late. Tap to follow up"
            due == null -> "Due today"
            k.dueHasTime -> "Due at ${fmtTime(due.toLocalTime())}"
            else -> "Due today"
        }
        val who = k.counterparty?.let { " · $it" } ?: ""
        val open = PendingIntent.getActivity(
            context, k.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(EXTRA_ID, k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(what: String, code: Int) = PendingIntent.getBroadcast(
            context, k.id.toInt() * 10 + code,
            Intent(context, ReminderActionReceiver::class.java).setAction(what).putExtra(EXTRA_ID, k.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setContentTitle(k.title)
            .setContentText("$whenText$who")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$whenText$who\n${k.dueExplanation ?: ""}".trim()))
            .setColor(0xFFC81E2C.toInt())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, if (k.direction == Direction.OwedToYou) "It came" else "Done", action(ACTION_DONE, 1))
            .addAction(0, "Snooze 1 h", action(ACTION_SNOOZE, 2))
            .build()
        NotificationManagerCompat.from(context).notify(k.id.toInt(), n)
        com.codefathers.knot.lab.Lab.logAsync("reminder", k.id, k.title, whenText)
        Log.i(TAG, "posted id=${k.id}")
    }

    const val ACTION_DONE = "com.codefathers.knot.DONE"
    const val ACTION_SNOOZE = "com.codefathers.knot.SNOOZE"
}

private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** The alarm fired: post the reminder if the knot is still open. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        val done = goAsync()
        receiverScope.launch {
            try {
                KnotApp.instance.repository.get(id)?.takeIf { it.status == Status.Open }?.let { Reminders.post(context, it) }
            } finally { done.finish() }
        }
    }
}

/** "Done" and "Snooze 1 h" on the reminder. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        val done = goAsync()
        receiverScope.launch {
            try {
                val repo = KnotApp.instance.repository
                when (intent.action) {
                    Reminders.ACTION_DONE -> { repo.untie(id, null); Reminders.cancel(context, id) }
                    Reminders.ACTION_SNOOZE -> {
                        repo.snooze(id, System.currentTimeMillis() + 3_600_000L)
                        NotificationManagerCompat.from(context).cancel(id.toInt())
                        repo.get(id)?.let { Reminders.schedule(context, it) }
                    }
                }
            } finally { done.finish() }
        }
    }
}

/** Alarms don't survive a reboot or an app update. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        receiverScope.launch {
            try { Reminders.rescheduleAll(context) } finally { done.finish() }
        }
    }
}
