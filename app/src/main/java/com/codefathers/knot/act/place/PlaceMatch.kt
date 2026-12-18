package com.codefathers.knot.act.place

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status

/** An app on the phone that can be opened from the launcher. */
data class AppInfo(val pkg: String, val label: String)

/**
 * Which app each open knot belongs to, for the right-place nudge: the app it was captured in
 * (when that's a shop, a bank or a travel app, not a chat or a browser), or an app named after
 * the other side ("Flipkart" refund -> the Flipkart app).
 */
object PlaceMatch {
    /** Apps that everything passes through. Opening them says nothing about a knot. */
    val GENERIC = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.google.android.apps.messaging", "com.samsung.android.messaging",
        "com.android.mms", "com.vivo.message", "com.google.android.gm", "com.samsung.android.email.provider", "com.microsoft.office.outlook",
        "com.android.chrome", "com.sec.android.app.sbrowser", "com.vivo.browser", "org.mozilla.firefox", "com.brave.browser", "com.microsoft.emmx",
        "com.instagram.android", "com.facebook.katana", "com.facebook.orca", "com.snapchat.android", "com.twitter.android",
        "com.google.android.googlequicksearchbox", "com.android.systemui", "com.android.settings", "com.sec.android.app.launcher",
        "com.bbk.launcher2", "com.google.android.apps.nexuslauncher", "com.codefathers.knot",
        "com.google.android.apps.photos", "com.sec.android.gallery3d", "com.vivo.gallery", "com.google.android.documentsui",
        "com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer", "com.google.android.contacts", "com.samsung.android.app.contacts",
        "com.google.android.youtube", "com.spotify.music",
    )

    /** Kinds of knot worth a nudge in their app: promises with a date coming up, and plans. */
    private val NUDGE_TYPES = CardType.entries.filter { it.promise }.toSet() + setOf(CardType.Event, CardType.Travel)

    private const val SOON_MS = 14L * 24 * 3_600_000

    fun relevant(k: Knot, now: Long): Boolean =
        k.status == Status.Open && k.type in NUDGE_TYPES && (k.snoozedUntil ?: 0L) <= now &&
            (k.dueAt == null || k.dueAt <= now + SOON_MS)

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun firstWord(s: String) = s.trim().split(Regex("[\\s\\-_.:]+")).firstOrNull()?.let(::norm).orEmpty()

    /** Whether an app's name is the knot's other side: "Flipkart" ~ "Flipkart", "Amazon" ~ "Amazon Shopping". */
    fun sameName(counterparty: String, label: String): Boolean {
        val c = norm(counterparty); val l = norm(label)
        if (c.length < 3 || l.length < 3) return false
        if (c == l) return true
        if (c.length >= 4 && l.startsWith(c)) return true
        if (l.length >= 4 && c.startsWith(l)) return true
        val cw = firstWord(counterparty); val lw = firstWord(label)
        return cw.length >= 4 && cw == lw
    }

    fun appsFor(k: Knot, apps: List<AppInfo>): Set<String> {
        val out = LinkedHashSet<String>()
        val installed = apps.associateBy { it.pkg }
        k.sourcePackage?.takeIf { it !in GENERIC && it in installed }?.let { out += it }
        val who = k.counterparty?.trim()?.takeIf { it.isNotEmpty() }
        if (who != null) for (a in apps) if (a.pkg !in GENERIC && sameName(who, a.label)) out += a.pkg
        return out
    }

    /** Package -> its knots, most urgent first (late and soonest due, then undated). */
    fun targets(knots: List<Knot>, apps: List<AppInfo>, now: Long): Map<String, List<Long>> {
        val map = LinkedHashMap<String, MutableList<Knot>>()
        for (k in knots) {
            if (!relevant(k, now)) continue
            for (p in appsFor(k, apps)) map.getOrPut(p) { mutableListOf() } += k
        }
        return map.mapValues { (_, ks) -> ks.sortedWith(compareBy<Knot>({ it.dueAt == null }, { it.dueAt })).map { it.id } }
    }

    /** Six hours between nudges for the same knot, however often its app is opened. */
    const val COOLDOWN_MS = 6L * 3_600_000

    fun mayNudge(lastAt: Long?, now: Long): Boolean = lastAt == null || now - lastAt >= COOLDOWN_MS
}
