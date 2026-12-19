package com.codefathers.knot.capture.sweep

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.codefathers.knot.KnotApp
import com.codefathers.knot.R
import com.codefathers.knot.capture.ShareActivity
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Understand
import com.codefathers.knot.understand.ocr.PictureReader
import com.codefathers.knot.understand.tier0.BaseTime
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Screenshot sweeper. Android wakes us when a new picture lands (no polling, no background
 * service). We read only screenshots, on the phone, and only ping when one holds a ticket, a bill,
 * a PNR or a deadline. Later, once that day is over, we offer to clear the screenshot.
 */
object Sweeper {
    private const val TAG = "Knot.Sweep"
    private const val WORK = "screenshot-sweeper"
    private const val CHANNEL = "sweeper"
    private const val PREFS = "sweeper"
    private const val SEEN = "seen_after"

    fun permission(): String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun canRead(context: Context): Boolean {
        if (ContextCompat.checkSelfPermission(context, permission()) == PackageManager.PERMISSION_GRANTED) return true
        return Build.VERSION.SDK_INT >= 34 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
    }

    /** Ask Android to wake us on the next new picture. One-shot, so the worker re-arms itself. */
    fun arm(context: Context) {
        if (!canRead(context)) { Log.w(TAG, "no photo permission, not armed"); return }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(SEEN)) prefs.edit().putLong(SEEN, System.currentTimeMillis() / 1000).apply()
        val req = OneTimeWorkRequestBuilder<SweeperWork>()
            .setConstraints(
                Constraints.Builder()
                    .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
                    .setTriggerContentUpdateDelay(4, TimeUnit.SECONDS)
                    .setTriggerContentMaxDelay(30, TimeUnit.SECONDS)
                    .build(),
            ).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
        Log.i(TAG, "armed")
    }

    fun disarm(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        Log.i(TAG, "disarmed")
    }

    /** Is this screenshot worth a knot? Tickets, trips, bills, renewals, deadlines. */
    fun worthIt(d: Draft): Boolean {
        if (d.blockedReason != null) return false
        val ids = d.entities.any { it.kind in setOf(Entity.Kind.Pnr, Entity.Kind.UpiId, Entity.Kind.WifiPassword) }
        val dated = d.due != null && d.type in setOf(
            CardType.Event, CardType.Travel, CardType.Bill, CardType.Renewal, CardType.Document, CardType.Refund, CardType.Delivery, CardType.Task, CardType.Poll,
        )
        return ids || dated || d.type in setOf(CardType.Travel, CardType.Wifi)
    }

    internal suspend fun run(context: Context) {
        if (Feature.ScreenshotSweeper !in Features.current(context) || !canRead(context)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val after = prefs.getLong(SEEN, System.currentTimeMillis() / 1000 - 60)
        var newest = after
        var read = 0
        var found = 0
        val cols = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.RELATIVE_PATH)
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols,
            "${MediaStore.Images.Media.DATE_ADDED} > ? AND ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            arrayOf(after.toString(), "%Screenshots%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext() && read < 5) {
                val id = c.getLong(0)
                val added = c.getLong(1)
                newest = maxOf(newest, added)
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                if (KnotApp.instance.repository.alreadyTied(uri.toString())) continue
                read++
                val p = PictureReader.read(context, listOf(uri), "image/*", allowVision = false) ?: continue
                val at = LocalDateTime.ofInstant(Instant.ofEpochSecond(added), ZoneId.systemDefault())
                val d = Understand.quick(p.text, BaseTime(at, fromMessage = true))
                if (worthIt(d)) { found++; notify(context, uri, d) }
            }
        }
        prefs.edit().putLong(SEEN, newest).apply()
        Log.i(TAG, "read=$read found=$found")
    }

    private fun notify(context: Context, uri: Uri, d: Draft) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screenshot sweeper", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a screenshot holds a ticket, a bill or a deadline"
            })
        }
        val tie = PendingIntent.getActivity(
            context, uri.hashCode(),
            Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_VIEW).setDataAndType(uri, "image/*")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val whenText = d.due?.let { "${fmtDay(it.date)}${it.time?.let { t -> ", " + fmtTime(t) } ?: ""}" }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
            .setColor(0xFFC81E2C.toInt())
            .setContentTitle("A ${d.type.label.lowercase()} in your screenshot")
            .setContentText(listOfNotNull(d.title, whenText).joinToString(" · "))
            .setContentIntent(tie)
            .addAction(0, "Tie it", tie)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(uri.hashCode(), n)
    }
}

class SweeperWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try { Sweeper.run(applicationContext) } finally {
            if (Feature.ScreenshotSweeper in Features.current(applicationContext)) Sweeper.arm(applicationContext)
        }
        return Result.success()
    }
}
