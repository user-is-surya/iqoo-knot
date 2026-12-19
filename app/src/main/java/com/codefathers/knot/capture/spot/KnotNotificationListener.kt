package com.codefathers.knot.capture.spot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.codefathers.knot.R
import com.codefathers.knot.capture.ProcessTextActivity
import com.codefathers.knot.capture.RememberActivity
import com.codefathers.knot.lab.Lab
import com.codefathers.knot.promise.Untie
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.understand.tier0.fmtDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Sees notifications only while "Knot noticed a promise" is on, and only acts on apps the user
 * picked. Nothing is stored: a promise gets a quiet "Tie it?" notification, a credit from a
 * banking or UPI app goes to the untie matcher, everything else is ignored.
 */
class KnotNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** On connect, a credit already sitting in the shade (it came while the reader was off) still unties. */
    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching { activeNotifications?.filter { it.packageName in Sms.APPS }?.forEach { onNotificationPosted(it) } }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (n.category in SKIP_CATEGORIES) return
        val text = textOf(n) ?: return
        // the reason a notification was passed over, never its text
        fun skip(why: String) = Log.d(TAG, "skip $pkg: $why")
        scope.launch {
            val on = Features.current(this@KnotNotificationListener)
            // a bank credit can come as RCS chat in Messages: no SMS broadcast, only this notification
            if (pkg in Sms.APPS && Feature.UntieSms in on) Untie.parse(text, pkg, sbn.postTime)?.let { Untie.onCredit(this@KnotNotificationListener, it); return@launch }
            if (pkg in Spotter.MONEY_APPS) {
                // banking and UPI apps: only "did money come back?", never a card
                if (Feature.UntieSms in on) Untie.parse(text, pkg, sbn.postTime)?.let { Untie.onCredit(this@KnotNotificationListener, it) }
                return@launch
            }
            if (Feature.PromiseSpotter !in on) { skip("spotter off"); return@launch }
            Spotter.markSeen(this@KnotNotificationListener, pkg)
            if (pkg !in Spotter.picked(this@KnotNotificationListener) || text.length < 8) { skip("app not picked (picked=${Spotter.picked(this@KnotNotificationListener).size} len=${text.length})"); return@launch }
            val key = (pkg + text).hashCode()
            synchronized(recent) { if (!recent.add(key)) { skip("seen already"); return@launch }; if (recent.size > 200) recent.remove(recent.first()) }
            // money that came in (a bank SMS in Messages): a kept promise, never a new one to tie
            Untie.parse(text, pkg, sbn.postTime)?.let { credit ->
                if (Feature.UntieSms in on) Untie.onCredit(this@KnotNotificationListener, credit) else skip("credit, untie off")
                return@launch
            }
            val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(sbn.postTime), ZoneId.systemDefault())
            val label = appLabel(pkg)
            val d = Spotter.read(text, at, pkg, label)
            if (!Spotter.worth(d)) { skip("not a promise (${d.type})"); return@launch }
            // never log the text, only that something was spotted
            Log.i(TAG, "noticed type=${d.type} due=${d.due != null} amount=${d.amountPaise != null} in $pkg")
            Lab.logAsync("noticed", null, "Noticed a promise", label)
            ask(this@KnotNotificationListener, text, pkg, label, d.title, d.due?.date?.let { "due ${fmtDay(it)}" }, key)
        }
    }

    private fun textOf(n: Notification): String? {
        val x = n.extras ?: return null
        // chat apps: the newest message of the conversation
        val msgs = x.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = msgs?.lastOrNull()?.let { b -> (b as? android.os.Bundle)?.getCharSequence("text")?.toString() }
        val big = x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val body = last ?: big ?: x.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        return body?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun appLabel(pkg: String): String? = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    companion object {
        private const val TAG = "Knot.Spot"
        private const val CHANNEL = "spot"
        private val SKIP_CATEGORIES = setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_ALARM)
        private val recent = LinkedHashSet<Int>()

        fun allowed(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            return flat.contains(ComponentName(context, KnotNotificationListener::class.java).flattenToString())
        }

        /** The system page where the user lets Knot see notifications. */
        fun settingsIntent(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, KnotNotificationListener::class.java).flattenToString())
            else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

        /** "Knot noticed a promise · Tie it?" Tapping opens the usual sheet with the message. */
        fun ask(context: Context, text: String, pkg: String, label: String?, title: String, due: String?, id: Int) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Promises Knot noticed", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When a message from an app you picked holds a promise, Knot asks if you want to tie it."
                })
            }
            val open = Intent(context, RememberActivity::class.java)
                .setAction(Intent.ACTION_PROCESS_TEXT)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                .putExtra(ProcessTextActivity.EXTRA_SOURCE, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val line = listOfNotNull(title, due).joinToString(" · ")
            val note = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_knot).setColor(0xFFC81E2C.toInt())
                .setContentTitle("Knot noticed a promise" + (label?.let { " in $it" } ?: ""))
                .setContentText(line)
                .setStyle(Notification.BigTextStyle().bigText("$line\n\u201C${text.take(160)}\u201D"))
                .setContentIntent(pi)
                .addAction(Notification.Action.Builder(null, "Tie it", pi).build())
                .setAutoCancel(true)
                .setColor(0xFFC81E2C.toInt())
                .build()
            runCatching { nm.notify(id, note) }
        }
    }
    private object Sms {
        val APPS = setOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms",
            "com.android.messaging", "com.vivo.message", "com.android.mms.service", "com.coloros.mms", "com.oneplus.mms")
    }
}
