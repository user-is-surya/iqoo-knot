package com.codefathers.knot.act

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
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
    val counterparty: String?,
    val sourcePackage: String?,
    val sourceLabel: String?,
    val text: String,
    /** When it was tied (null for a card not saved yet). */
    val savedAt: Long? = null,
    val knotId: Long? = null,
) {
    fun ref(kind: Entity.Kind) = refs.firstOrNull { it.first == kind.name }?.second

    companion object {
        fun of(d: Draft) = ActionInput(
            d.type, d.direction, d.title, d.due?.dueAt, d.due?.time != null, d.place,
            d.refs.map { it.kind.name to it.value }, d.amountPaise, d.counterparty, d.sourcePackage, d.sourceLabel, d.fullText ?: d.text,
        )

        fun of(k: Knot) = ActionInput(
            k.type, k.direction, k.title, k.dueAt?.let(::localOf), k.dueHasTime, k.place,
            k.refList, k.amountPaise, k.counterparty, k.sourcePackage, k.sourceLabel, k.sourceText,
            savedAt = k.createdAt, knotId = k.id,
        )
    }
}

/**
 * One thing Knot can do for you. It only ever opens an app with the details filled in; the
 * intent is built up front so we can check an app exists before showing the button.
 */
data class KnotAction(
    val id: String, val label: String, val intent: Intent, val chooser: String? = null,
    /** Put this on the clipboard first (marked sensitive), e.g. a Wi-Fi password on older phones. */
    val copy: String? = null,
    /** Knot Agent does this one step by step in the other app, stopping before the final button. */
    val agent: com.codefathers.knot.act.agent.AgentScript? = null,
    /** Knot's pilot walks you to the cancel button of this service (never presses it). */
    val cancel: com.codefathers.knot.act.agent.KnownService? = null,
) {
    fun run(ctx: Context, knotId: Long? = null, title: String? = null) {
        if (id == "cancel_walk") {
            val svc = cancel
            com.codefathers.knot.act.agent.KnotAgent.pilot(
                ctx, com.codefathers.knot.act.agent.Goal.Cancel, svc?.name ?: "this subscription",
                com.codefathers.knot.act.fill.Profile(), pkg = null, url = intent.dataString,
            ) { finished -> if (finished && knotId != null) com.codefathers.knot.promise.Trials.askCancelled.value = knotId }
            com.codefathers.knot.lab.Lab.logAsync("action", knotId, title, label)
            return
        }
        agent?.let { com.codefathers.knot.act.agent.KnotAgent.start(ctx, it.copy(knotId = it.knotId ?: knotId)); return }
        copy?.let { Actions.copySensitive(ctx, it) }
        if (Actions.launch(ctx, if (chooser != null) Intent.createChooser(intent, chooser) else intent, id)) {
            com.codefathers.knot.lab.Lab.logAsync("action", knotId, title, label)
        }
    }
}

/**
 * Level A actions: plain Android intents. Nothing is sent, paid or submitted without the
 * user's own tap in the other app; UPI stops at the PIN screen.
 */
object Actions {
    private const val TAG = "Knot.Act"

    /** The actions that make sense for this knot and that some app on this phone can do. */
    fun forInput(a: ActionInput, ctx: Context): List<KnotAction> = all(a).filter { canRun(ctx, it.intent) }

    /**
     * The actions a knot gets, by id, without building any intent (the eval scores routing with
     * this on the PC). Same guards, same order as [all].
     */
    fun kinds(a: ActionInput): List<String> = buildList {
        if (a.due != null && a.type !in NO_CALENDAR) add("calendar")
        if (a.ref(Entity.Kind.UpiId) != null && a.direction == Direction.YouOwe) add("upi")
        if (a.type == CardType.Renewal) add("cancel_walk")
        if (a.place?.let(::onTheMap) == true) add("maps")
        if (a.ref(Entity.Kind.WifiName) != null) add("wifi")
        if (a.ref(Entity.Kind.OrderId) != null && a.type == CardType.Refund && a.direction == Direction.OwedToYou) add("refund_agent")
        if (a.ref(Entity.Kind.Phone) != null) add("call")
        if (a.ref(Entity.Kind.Url) != null) add("link")
        if (a.ref(Entity.Kind.Email) != null) add("email")
        if (a.type == CardType.Iou && a.direction == Direction.OwedToYou && a.counterparty != null && a.amountPaise != null) add("nudge")
    }

    fun all(a: ActionInput): List<KnotAction> = buildList {
        val zone = ZoneId.systemDefault()

        // an event that already happened ("This was on Sat 19 Dec") gets no calendar entry
        val over = a.due != null && !a.type.promise && a.due.toLocalDate().isBefore(java.time.LocalDate.now())
        if (a.due != null && a.type !in NO_CALENDAR && !over) {
            val start = a.due.atZone(zone).toInstant().toEpochMilli()
            add(
                KnotAction(
                    "calendar", "Add to calendar",
                    Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, a.title)
                        .putExtra(CalendarContract.Events.DESCRIPTION, a.text.take(500))
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, if (a.hasTime) start else a.due.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli())
                        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, !a.hasTime)
                        .apply {
                            if (a.hasTime) putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000L)
                            a.place?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                        },
                ),
            )
        }

        a.ref(Entity.Kind.UpiId)?.takeIf { a.direction == Direction.YouOwe }?.let { vpa ->
            val uri = Uri.Builder().scheme("upi").authority("pay")
                .appendQueryParameter("pa", vpa)
                .apply { a.amountPaise?.let { appendQueryParameter("am", "%d.%02d".format(it / 100, it % 100)) } }
                .appendQueryParameter("cu", "INR")
                .appendQueryParameter("tn", a.title.take(40))
                .build()
            add(KnotAction("upi", "Pay ${a.amountPaise?.let { "₹" + "%,d".format(it / 100) } ?: ""} by UPI".replace("  ", " "), Intent(Intent.ACTION_VIEW, uri), "Pay with"))
        }

        if (a.type == CardType.Renewal) {
            val svc = com.codefathers.knot.act.agent.Services.find("${a.counterparty.orEmpty()} ${a.title} ${a.text.take(200)}")
                ?: com.codefathers.knot.act.agent.Services.byPackage(a.sourcePackage)
            val url = svc?.cancelUrl ?: com.codefathers.knot.act.agent.Services.playSubscriptions(svc?.pkg)
            add(KnotAction("cancel_walk", "Walk me to cancel", Intent(Intent.ACTION_VIEW, Uri.parse(url)), cancel = svc))
            add(KnotAction("subscriptions", "Manage subscriptions", Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions"))))
        }

        a.place?.takeIf(::onTheMap)?.let { place ->
            add(KnotAction("maps", "Directions", Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place)))))
        }

        a.ref(Entity.Kind.WifiName)?.let { ssid -> add(wifi(ssid, a.ref(Entity.Kind.WifiPassword))) }

        // Knot Agent: a refund that's owed to you can be chased in the shop's own help form
        // (only on refunds from our Demo Shop or the Demo kit: on a real Flipkart refund it would open a test app)
        a.ref(Entity.Kind.OrderId)?.takeIf { a.type == CardType.Refund && a.direction == Direction.OwedToYou && isDemo(a) }?.let { order ->
            add(refundAgent(a, order))
        }

        a.ref(Entity.Kind.Phone)?.let { phone ->
            add(KnotAction("call", "Call", Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' }))))
        }

        a.ref(Entity.Kind.Url)?.let { url ->
            val u = if (url.startsWith("http", true)) url else "https://$url"
            add(KnotAction("link", "Open link", Intent(Intent.ACTION_VIEW, Uri.parse(u))))
        }

        a.ref(Entity.Kind.Email)?.let { email ->
            add(KnotAction("email", "Email", Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).putExtra(Intent.EXTRA_SUBJECT, a.title)))
        }

        // money a friend owes: a friendly nudge, ready to send in any chat app
        if (a.type == CardType.Iou && a.direction == Direction.OwedToYou && a.counterparty != null && a.amountPaise != null) {
            val what = Regex("(?i) for (.+)$").find(a.title)?.groupValues?.get(1)
            add(KnotAction("nudge", "Nudge ${a.counterparty.substringBefore(' ')}", Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, com.codefathers.knot.understand.Split.nudge(a.counterparty, a.amountPaise, what, null)), "Send to ${a.counterparty.substringBefore(' ')}"))
        }

        // back to the chat it came from (polls, replies)
        if (a.sourcePackage != null && a.sourcePackage != "com.android.shell" && a.type in BACK_TO_SOURCE) {
            add(KnotAction("open_source", if (a.type == CardType.Poll) "Open poll in ${a.sourceLabel ?: "the app"}" else "Open ${a.sourceLabel ?: "the app"}", Intent(Intent.ACTION_MAIN).setPackage(a.sourcePackage).addCategory(Intent.CATEGORY_LAUNCHER)))
        }

        val body = buildString {
            append(a.title)
            a.due?.let { append("\n${fmtDay(it.toLocalDate())}${if (a.hasTime) ", " + fmtTime(it.toLocalTime()) else ""}") }
            a.place?.let { append("\n$it") }
        }
        add(KnotAction("share", "Share", Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "Share"))
    }

    /**
     * Join a Wi-Fi network. Android 11+: the system's own "Save this network?" sheet, filled in,
     * one tap (no permission needed, works on any phone maker's Android). Older phones, or a
     * password WPA2 can't take: the password goes on the clipboard and the Wi-Fi panel opens.
     */
    fun wifi(ssid: String, password: String?): KnotAction {
        val wpaOk = password == null || password.length in 8..63
        if (Build.VERSION.SDK_INT >= 30 && wpaOk) {
            val suggestion = WifiNetworkSuggestion.Builder().setSsid(ssid)
                .apply { if (password != null) setWpa2Passphrase(password) }
                .build()
            return KnotAction(
                "wifi", "Join $ssid",
                Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(suggestion)),
            )
        }
        val panel = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
        return KnotAction("wifi", "Join $ssid", panel, copy = password)
    }

    fun copySensitive(ctx: Context, text: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("Knot", text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Password copied", Toast.LENGTH_SHORT).show()
    }

    private val NO_CALENDAR = setOf(CardType.Wifi, CardType.Reference, CardType.Contact, CardType.Place)
    private val BACK_TO_SOURCE = setOf(CardType.Poll, CardType.Task, CardType.Callback, CardType.Iou)

    private val ROOM = Regex("\\b(hall|room|lab|block|class|cabin|floor|seminar|auditorium|desk|ground|canteen|library|staff ?room|bay)\\b", RegexOption.IGNORE_CASE)
    private val ON_MAP = Regex("\\b(road|rd|street|st|nagar|salai|layout|colony|main|cross|mall|hospital|clinic|cinemas?|pvr|inox|theatre|station|airport|hotel|restaurant|cafe|college|university|temple|church|mosque|park|beach|bank|market|bazaar|stadium|apollo|sector|phase|avenue|lane|chennai|bengaluru|bangalore|mumbai|delhi|hyderabad|kolkata|pune|coimbatore|madurai|kochi|vanagaram)\\b|\\b\\d{6}\\b", RegexOption.IGNORE_CASE)

    /** Room numbers and halls inside a campus aren't on a map; streets, malls and hospitals are. */
    fun onTheMap(place: String): Boolean {
        if (ON_MAP.containsMatchIn(place)) return true
        if (ROOM.containsMatchIn(place)) return false
        // a proper name of two or more words ("Phoenix Marketcity", "Sathyam Cinemas") is worth a try
        return place.trim().split(Regex("\\s+")).count { it.firstOrNull()?.isUpperCase() == true } >= 2
    }

    private fun canRun(ctx: Context, i: Intent): Boolean =
        i.action == Intent.ACTION_SEND || ctx.packageManager.queryIntentActivities(i, 0).isNotEmpty()

    private val DAY = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM uuuu", java.util.Locale.ENGLISH)

    /** A knot from Knot's own Demo Shop, or one of the Demo kit's sample messages. */
    fun isDemo(a: ActionInput): Boolean =
        a.sourcePackage?.startsWith("com.codefathers.knotdemo") == true ||
            runCatching { com.codefathers.knot.ui.settings.DemoSamples.marks() }.getOrDefault(emptyList())
                .any { m -> m.isNotBlank() && a.text.contains(m) }

    fun refundAgent(a: ActionInput, order: String): KnotAction {
        val initiated = java.time.Instant.ofEpochMilli(a.savedAt ?: System.currentTimeMillis()).atZone(ZoneId.systemDefault()).toLocalDate()
        val script = com.codefathers.knot.act.agent.Scripts.refundRequest(
            a.knotId, order,
            a.amountPaise?.let { (it / 100).toString() },
            initiated.format(DAY),
            a.due?.toLocalDate()?.format(DAY),
        )
        val open = script.steps.first() as com.codefathers.knot.act.agent.Step.Open
        return KnotAction("agent_refund", "Raise a request in Demo Shop", Intent().setClassName(open.pkg, open.cls), agent = script)
    }

    fun launch(ctx: Context, i: Intent, what: String): Boolean {
        return try {
            if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            Log.i(TAG, "action=$what")
            true
        } catch (_: ActivityNotFoundException) {
            Log.w(TAG, "action=$what no app")
            Toast.makeText(ctx, "No app on this phone can do that", Toast.LENGTH_SHORT).show()
            false
        }
    }
}
