package com.codefathers.knot.promise

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.codefathers.knot.KnotApp
import com.codefathers.knot.MainActivity
import com.codefathers.knot.R
import com.codefathers.knot.act.Actions
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.fmtTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "Leave by" reminder for a trip or an event with a time: one exact alarm, some minutes before
 * it starts, with Directions on it. Set from a bundle; the lead time is the user's choice.
 */
object LeaveBy {
    private const val TAG = "Knot.Leave"
    private const val BASE = 7_000_000
    private const val PREFS = "leave_by"

    private val FLIGHT = Regex("(?i)\\b(flight|airport|boarding pass|boarding gate|terminal [0-9A-Z]|airlines?|indigo|air india|akasa|spicejet|vistara)\\b|\\b(6E|AI|QP|SG|UK|IX|I5)[ -]?\\d{2,4}\\b")
    private val BUS = Regex("(?i)\\b(bus|redbus|ksrtc|tnstc|setc|apsrtc|tsrtc|msrtc|volvo|sleeper coach|boarding point)\\b")

    /** Minutes before: 3 h for a flight, 45 min for a bus, 1 h for a train or anything else. */
    fun defaultLead(k: Knot): Int = when {
        k.type == CardType.Travel && FLIGHT.containsMatchIn(k.sourceText + " " + k.title) -> 180
        k.type == CardType.Travel && BUS.containsMatchIn(k.sourceText + " " + k.title) -> 45
        else -> 60
    }

    /** When the reminder fires, or null if there's no time to leave by (or it's past). */
    fun at(k: Knot, lead: Int, now: Long = System.currentTimeMillis()): Long? {
        if (k.status != Status.Open || !k.dueHasTime) return null
        val due = k.dueAt ?: return null
        return (due - lead * 60_000L).takeIf { it > now }
    }

    fun canLeave(k: Knot) = k.status == Status.Open && k.dueHasTime && k.dueAt != null && k.type in setOf(CardType.Travel, CardType.Event)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun lead(context: Context, id: Long): Int? = prefs(context).getInt(id.toString(), -1).takeIf { it > 0 }

    fun set(context: Context, k: Knot, lead: Int) {
        prefs(context).edit().putInt(k.id.toString(), lead).apply()
        schedule(context, k)
        com.codefathers.knot.lab.Lab.logAsync("leave_by", k.id, k.title, "$lead min before")
    }

    fun schedule(context: Context, k: Knot) {
        val lead = lead(context, k.id) ?: return
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pending(context, k.id)
        val at = at(k, lead)
        if (at == null) { am.cancel(pi); return }
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        Log.i(TAG, "leave id=${k.id} lead=$lead in_min=${(at - System.currentTimeMillis()) / 60_000}")
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
        NotificationManagerCompat.from(context).cancel(BASE + id.toInt())
    }

    private fun pending(context: Context, id: Long) = PendingIntent.getBroadcast(
        context, BASE + id.toInt(), Intent(context, LeaveByReceiver::class.java).putExtra(Reminders.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun post(context: Context, k: Knot) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val due = localOf(k.dueAt ?: return)
        Reminders.ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, BASE + k.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(Reminders.EXTRA_ID, k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = "${k.title} at ${fmtTime(due.toLocalTime())}" + (k.place?.let { " · $it" } ?: "")
        val b = NotificationCompat.Builder(context, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setColor(0xFFC81E2C.toInt())
            .setContentTitle("Time to leave")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + DayPass.details(k).takeIf { it.isNotEmpty() }?.joinToString(" · ", "\n").orEmpty()))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
        k.place?.takeIf(Actions::onTheMap)?.let { place ->
            b.addAction(0, "Directions", PendingIntent.getActivity(
                context, BASE + k.id.toInt() + 500_000,
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ))
        }
        NotificationManagerCompat.from(context).notify(BASE + k.id.toInt(), b.build())
        com.codefathers.knot.lab.Lab.logAsync("reminder", k.id, k.title, "leave by")
        Log.i(TAG, "posted leave id=${k.id}")
    }
}

private val leaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class LeaveByReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        val done = goAsync()
        leaveScope.launch {
            try {
                KnotApp.instance.repository.get(id)?.takeIf { it.status == Status.Open }?.let { LeaveBy.post(context, it) }
            } finally { done.finish() }
        }
    }
}
