package com.codefathers.knot.promise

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
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.fmtTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** One calm note at 9 PM: tomorrow's knots, and anything already late. */
object NightBrief {
    private const val TAG = "Knot.Brief"
    private const val CHANNEL = "brief"
    private const val NOTE_ID = 9_000_001
    val AT: LocalTime = LocalTime.of(21, 0)

    fun schedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val next = now.toLocalDate().atTime(AT).let { if (it.isAfter(now.plusMinutes(1))) it else it.plusDays(1) }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        context.getSystemService(AlarmManager::class.java).setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60_000L, pending(context))
        Log.i(TAG, "next brief ${next.toLocalDate()} ${next.toLocalTime()}")
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context))
        NotificationManagerCompat.from(context).cancel(NOTE_ID)
    }

    private fun pending(context: Context) = PendingIntent.getBroadcast(
        context, NOTE_ID, Intent(context, NightBriefReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The lines of the brief, or empty when there's nothing to say (then we stay quiet). */
    fun lines(open: List<Knot>, today: LocalDate): Pair<List<String>, Int> {
        val tomorrow = today.plusDays(1)
        val dueTomorrow = open.filter { it.dueAt != null && localOf(it.dueAt).toLocalDate() == tomorrow }
            .sortedWith(compareBy({ !it.dueHasTime }, { it.dueAt }))
        val late = open.count { it.dueAt != null && localOf(it.dueAt).toLocalDate().isBefore(today) && it.direction != com.codefathers.knot.knots.Direction.None }
        return dueTomorrow.map { k ->
            val t = if (k.dueHasTime) fmtTime(localOf(k.dueAt!!).toLocalTime()) else "Any time"
            "$t · ${k.title}" + (k.place?.let { " · $it" } ?: "")
        } to late
    }

    suspend fun post(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val (lines, late) = lines(KnotApp.instance.repository.openWithDue(), LocalDate.now())
        if (lines.isEmpty() && late == 0) { Log.i(TAG, "nothing tomorrow, stayed quiet"); return }
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Night-before brief", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Tomorrow's knots, once a night"
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        val title = when {
            lines.isEmpty() -> "Nothing due tomorrow"
            lines.size == 1 -> "Tomorrow: 1 thing"
            else -> "Tomorrow: ${lines.size} things"
        }
        val lateLine = if (late > 0) "$late ${if (late == 1) "knot is" else "knots are"} late" else null
        val style = NotificationCompat.InboxStyle().also { s -> lines.take(6).forEach { s.addLine(it) }; lateLine?.let { s.addLine(it) } }
        val open = PendingIntent.getActivity(
            context, NOTE_ID, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setColor(0xFFC81E2C.toInt())
            .setContentTitle(title)
            .setContentText(lines.firstOrNull() ?: lateLine)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTE_ID, n)
        Log.i(TAG, "posted lines=${lines.size} late=$late")
    }
}

private val briefScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class NightBriefReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        briefScope.launch {
            try {
                if (Feature.NightBrief in Features.current(context)) {
                    NightBrief.post(context)
                    NightBrief.schedule(context, LocalDateTime.now().plusMinutes(5))
                }
            } finally { done.finish() }
        }
    }
}
