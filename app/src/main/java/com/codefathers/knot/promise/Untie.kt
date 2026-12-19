package com.codefathers.knot.promise

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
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
import com.codefathers.knot.settings.Feature
import com.codefathers.knot.settings.Features
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Extractors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Money that came in, as read from a bank or UPI SMS. Nothing else from the SMS is kept. */
data class Credit(val paise: Long, val upiRef: String?, val text: String, val sender: String?, val at: Long)

/**
 * Unties promises when they're kept: a credit SMS for the same amount as an open refund or IOU,
 * within its window, unties that knot. The SMS itself is never stored.
 */
object Untie {
    private const val TAG = "Knot.Untie"
    private const val CHANNEL = "untie"
    private val CREDIT = Regex("(?i)\\b(credited|received|deposited|refund(?:ed)? (?:of|for)?|reversal|reversed|added to your|cashback of|has been refunded)\\b")
    private val DEBIT = Regex("(?i)\\b(debited|spent|withdrawn|paid to|sent to|deducted|purchase of)\\b")
    private val OTP = Regex("(?i)\\b(otp|one time password|verification code)\\b")
    private const val WINDOW_MS = 60L * 24 * 3_600_000

    /** A credit, if this SMS says money came in (and isn't an OTP or a debit). */
    fun parse(body: String, sender: String?, at: Long): Credit? {
        if (OTP.containsMatchIn(body) || !CREDIT.containsMatchIn(body)) return null
        // "debited from A/c ... credited to B" is money going out: only trust a credit that comes first
        val d = DEBIT.find(body)?.range?.first ?: Int.MAX_VALUE
        val c = CREDIT.find(body)!!.range.first
        if (d < c) return null
        val e = Extractors.extract(body)
        val money = e.firstOrNull { it.kind == Entity.Kind.Money && it.paise != null } ?: return null
        val ref = e.firstOrNull { it.kind == Entity.Kind.UpiRef }?.value
        return Credit(money.paise!!, ref, body, sender, at)
    }

    /** The open knot this credit settles, if exactly one fits. Amount must match; a name helps decide. */
    fun match(c: Credit, open: List<Knot>): Knot? {
        val fits = open.filter { k ->
            k.status == Status.Open && k.direction == Direction.OwedToYou && k.amountPaise != null &&
                kotlin.math.abs(k.amountPaise - c.paise) <= 100 && // within a rupee (rounding)
                k.createdAt <= c.at && c.at - k.createdAt <= WINDOW_MS &&
                k.type in setOf(CardType.Refund, CardType.Iou, CardType.Delivery, CardType.Callback, CardType.Task)
        }
        if (fits.size <= 1) return fits.firstOrNull()
        val hay = (c.text + " " + (c.sender ?: "")).lowercase()
        val named = fits.filter { k -> k.counterparty?.lowercase()?.split(Regex("\\s+"))?.any { it.length >= 3 && hay.contains(it) } == true }
        return when {
            named.size == 1 -> named[0]
            // same amount, no name to tell them apart: the one due soonest
            else -> (named.ifEmpty { fits }).minByOrNull { it.dueAt ?: Long.MAX_VALUE }
        }
    }

    suspend fun onCredit(context: Context, c: Credit) {
        val repo = KnotApp.instance.repository
        val k = match(c, repo.openOwedWithAmount()) ?: run { Log.i(TAG, "credit, no match"); return }
        val note = "${Extractors.formatRupees(c.paise)} credited" + (c.upiRef?.let { ", UPI ref $it" } ?: "")
        repo.untie(k.id, note)
        Log.i(TAG, "untied id=${k.id}")
        notify(context, k, c)
    }

    private fun notify(context: Context, k: Knot, c: Credit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Untied", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When money you were owed comes back"
            })
        }
        val open = PendingIntent.getActivity(
            context, 7_000_000 + k.id.toInt(),
            Intent(context, MainActivity::class.java).putExtra(Reminders.EXTRA_ID, k.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notThis = PendingIntent.getBroadcast(
            context, 7_500_000 + k.id.toInt(),
            Intent(context, UntieUndoReceiver::class.java).putExtra(Reminders.EXTRA_ID, k.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_knot)
            .setColor(0xFF2E7D5B.toInt())
            .setContentTitle("Your ${Extractors.formatRupees(c.paise)} is back")
            .setContentText("Untied: ${k.title}")
            .setContentIntent(open)
            .addAction(0, "Not this one", notThis)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(7_000_000 + k.id.toInt(), n)
    }
}

private val untieScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Incoming SMS: only checked when the user turned on "Untie from SMS". */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val body = msgs.joinToString("") { it.messageBody.orEmpty() }
        val sender = msgs.firstOrNull()?.originatingAddress
        val at = msgs.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        val done = goAsync()
        untieScope.launch {
            try {
                if (Feature.UntieSms in Features.current(context)) Untie.parse(body, sender, at)?.let { Untie.onCredit(context, it) }
            } finally { done.finish() }
        }
    }
}

/** "Not this one": put the knot back. */
class UntieUndoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        val done = goAsync()
        untieScope.launch {
            try {
                KnotApp.instance.repository.reopen(id)
                NotificationManagerCompat.from(context).cancel(7_000_000 + id.toInt())
            } finally { done.finish() }
        }
    }
}
