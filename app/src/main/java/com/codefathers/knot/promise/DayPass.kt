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
import android.graphics.BitmapFactory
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
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.tier0.fmtTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import java.time.ZoneId

/**
 * Day-of pass: on the day of a show, trip or exam, the ticket sits on the lock screen from
 * 7 AM until a couple of hours after it starts. One tap from the gate, no hunting in Gallery.
 */
object DayPass {
    private const val TAG = "Knot.Pass"
    private const val CHANNEL = "pass"
    private const val BASE = 8_000_000
    val TYPES = setOf(CardType.Event, CardType.Travel, CardType.Document)
    private val MORNING: LocalTime = LocalTime.of(7, 0)
    private const val AFTER_MS = 2 * 3_600_000L

    /** When to show the pass, and when it goes away; null if this knot gets no pass. */
    fun window(k: Knot, now: Long = System.currentTimeMillis()): Pair<Long, Long>? {
        if (k.status != Status.Open || k.type !in TYPES) return null
        val dueAt = k.dueAt ?: return null
        val zone = ZoneId.systemDefault()
        val day = localOf(dueAt).toLocalDate()
        val start = day.atTime(MORNING).atZone(zone).toInstant().toEpochMilli()
        val end = if (k.dueHasTime) dueAt + AFTER_MS else day.atTime(23, 59).atZone(zone).toInstant().toEpochMilli()
        if (now >= end) return null
        return maxOf(start, now + 1_000) to end
    }

    /** The details worth seeing at the gate: seat, screen, coach, berth, gate, platform, and IDs. */
    fun details(k: Knot): List<String> {
        val bits = SEAT.findAll(k.sourceText).map { "${it.groupValues[1].trim().replaceFirstChar(Char::uppercase)} ${it.groupValues[2].trim()}" }.distinct().take(3).toList()
        val ids = k.refList.filter { it.first in setOf("Pnr", "OrderId", "Reference") }.map { "${if (it.first == "Pnr") "PNR" else "ID"} ${it.second}" }
        return bits + ids
    }

    private val SEAT = Regex("(?i)\\b(screen|audi|seats?|row|coach|berth|gate|platform|hall|room|centre code)\\s*[:#-]?\\s*([A-Z]?\\d[A-Z0-9]{0,3}(?:\\s*,\\s*[A-Z]?\\d[A-Z0-9]{0,3}){0,5})")

    fun schedule(context: Context, k: Knot) {
        val pi = pending(context, k.id)
        val am = context.getSystemService(AlarmManager::class.java)
        val w = if (Features.isOn(Feature.DayPass)) window(k) else null
        if (w == null) { am.cancel(pi); return }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, w.first, pi)
        Log.i(TAG, "pass id=${k.id} in_min=${(w.first - System.currentTimeMillis()) / 60_000}")
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
        NotificationManagerCompat.from(context).cancel(BASE + id.toInt())
    }

    private fun pending(context: Context, id: Long) = PendingIntent.getBroadcast(
        context, BASE + id.toInt(), Intent(context, DayPassReceiver::class.java).putExtra(Reminders.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun post(context: Context, k: Knot) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val (_, end) = window(k) ?: return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Day-of pass", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Today's ticket, on the lock screen"
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
        val time = if (k.dueHasTime) fmtTime(localOf(k.dueAt!!).toLocalTime()) else "Today"
        val line1 = listOfNotNull(time, k.place).joinToString(" · ")
        val line2 = details(k).joinToString(" · ")
        val open = PendingIntent.getActivity(
            context, BASE + k.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(Reminders.EXTRA_ID, k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setColor(0xFFF2A51A.toInt())
            .setContentTitle(k.title)
            .setContentText(line1)
            .setSubText("Today")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setTimeoutAfter(end - System.currentTimeMillis())
            .setContentIntent(open)
        val picture = k.attachment?.let { File(it) }?.takeIf { it.isFile }?.let { f ->
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 2 })
        }
        if (picture != null) {
            b.setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).setSummaryText(listOf(line1, line2).filter { it.isNotBlank() }.joinToString("\n")))
        } else {
            b.setStyle(NotificationCompat.BigTextStyle().bigText(listOf(line1, line2).filter { it.isNotBlank() }.joinToString("\n")))
        }
        k.place?.takeIf(Actions::onTheMap)?.let { place ->
            val maps = PendingIntent.getActivity(
                context, BASE + k.id.toInt() + 500_000,
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(0, "Directions", maps)
        }
        NotificationManagerCompat.from(context).notify(BASE + k.id.toInt(), b.build())
        Log.i(TAG, "posted pass id=${k.id} picture=${picture != null}")
    }
}

private val passScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class DayPassReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        val done = goAsync()
        passScope.launch {
            try {
                if (Feature.DayPass in Features.current(context)) KnotApp.instance.repository.get(id)?.let { DayPass.post(context, it) }
            } finally { done.finish() }
        }
    }
}
