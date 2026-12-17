package com.codefathers.knot.act

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import android.widget.Toast
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.ui.components.localOf
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.tier0.Entity
import java.time.LocalDateTime
import java.time.ZoneId

/** Everything an action might need, from a draft or a saved knot. */
data class ActionInput(
    val type: CardType,
    val direction: Direction,
    val title: String,
    val due: LocalDateTime?,
    val hasTime: Boolean,
    val place: String?,
    val refs: List<Pair<String, String>>,
    val amountPaise: Long?,
    val sourcePackage: String?,
    val sourceLabel: String?,
    val text: String,
) {
    fun ref(kind: Entity.Kind) = refs.firstOrNull { it.first == kind.name }?.second

    companion object {
        fun of(d: Draft) = ActionInput(
            d.type, d.direction, d.title, d.due?.dueAt, d.due?.time != null, d.place,
            d.refs.map { it.kind.name to it.value }, d.amountPaise, d.sourcePackage, d.sourceLabel, d.fullText ?: d.text,
        )

        fun of(k: Knot) = ActionInput(
            k.type, k.direction, k.title, k.dueAt?.let(::localOf), k.dueHasTime, k.place,
            k.refList, k.amountPaise, k.sourcePackage, k.sourceLabel, k.sourceText,
        )
    }
}

/** One thing Knot can do for you. It only ever opens an app with the details filled in. */
data class KnotAction(val id: String, val label: String, val run: (Context) -> Unit)

/**
 * Level A actions: plain Android intents. Nothing is sent, paid or submitted without the
 * user's own tap in the other app; UPI stops at the PIN screen.
 */
object Actions {
    private const val TAG = "Knot.Act"

    fun forInput(a: ActionInput): List<KnotAction> = buildList {
        val zone = ZoneId.systemDefault()

        // back to where it came from: polls, replies, anything that needs the original app
        if (a.sourcePackage != null && a.sourcePackage != "com.android.shell") {
            val label = when (a.type) {
                CardType.Poll -> "Vote in ${a.sourceLabel ?: "the chat"}"
                else -> "Open ${a.sourceLabel ?: "the app"}"
            }
            add(KnotAction("open_source", label) { ctx ->
                val i = ctx.packageManager.getLaunchIntentForPackage(a.sourcePackage)
                if (i != null) launch(ctx, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "open_source") else toast(ctx, "That app isn't installed")
            })
        }

        a.ref(Entity.Kind.UpiId)?.takeIf { a.direction == Direction.YouOwe }?.let { vpa ->
            add(KnotAction("upi", "Pay with UPI") { ctx ->
                val uri = Uri.Builder().scheme("upi").authority("pay")
                    .appendQueryParameter("pa", vpa)
                    .apply { a.amountPaise?.let { appendQueryParameter("am", "%d.%02d".format(it / 100, it % 100)) } }
                    .appendQueryParameter("cu", "INR")
                    .appendQueryParameter("tn", a.title.take(40))
                    .build()
                launch(ctx, Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), "Pay with"), "upi")
            })
        }

        if (a.due != null && a.type in CALENDAR_TYPES) {
            add(KnotAction("calendar", "Add to calendar") { ctx ->
                val start = a.due.atZone(zone).toInstant().toEpochMilli()
                val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, a.title)
                    .putExtra(CalendarContract.Events.DESCRIPTION, a.text.take(500))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, if (a.hasTime) start else a.due.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli())
                    .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, !a.hasTime)
                    .apply {
                        if (a.hasTime) putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000L)
                        a.place?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                    }
                launch(ctx, i, "calendar")
            })
        }

        a.place?.let { place ->
            add(KnotAction("maps", "Open in Maps") { ctx ->
                launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))), "maps")
            })
        }

        a.ref(Entity.Kind.Phone)?.let { phone ->
            add(KnotAction("call", "Call") { ctx -> launch(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' })), "call") })
        }

        a.ref(Entity.Kind.Url)?.let { url ->
            add(KnotAction("link", "Open link") { ctx ->
                val u = if (url.startsWith("http", true)) url else "https://$url"
                launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(u)), "link")
            })
        }

        a.ref(Entity.Kind.Email)?.let { email ->
            add(KnotAction("email", "Email") { ctx ->
                launch(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).putExtra(Intent.EXTRA_SUBJECT, a.title), "email")
            })
        }

        add(KnotAction("share", "Share") { ctx ->
            val body = buildString {
                append(a.title)
                a.due?.let { append("\nDue: ${it.toLocalDate()}${if (a.hasTime) " ${it.toLocalTime()}" else ""}") }
                a.place?.let { append("\nWhere: $it") }
            }
            launch(ctx, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "Share"), "share")
        })
    }

    private val CALENDAR_TYPES = setOf(CardType.Event, CardType.Task, CardType.Bill, CardType.Travel, CardType.Delivery, CardType.Callback, CardType.Poll, CardType.Iou, CardType.Refund)

    private fun launch(ctx: Context, i: Intent, what: String) {
        try {
            if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            Log.i(TAG, "action=$what")
        } catch (_: ActivityNotFoundException) {
            Log.w(TAG, "action=$what no app")
            toast(ctx, "No app on this phone can do that")
        }
    }

    private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
}
