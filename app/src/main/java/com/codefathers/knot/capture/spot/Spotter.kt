package com.codefathers.knot.capture.spot

import android.content.Context
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Understand
import com.codefathers.knot.understand.tier0.BaseTime
import java.time.LocalDateTime

/**
 * "Knot noticed a promise": decides whether a notification from an app the user picked holds a
 * promise worth asking about. Rules only (instant, no model), and it never saves anything: the
 * most it does is ask "Tie it?".
 */
object Spotter {

    /** Apps that usually carry promises (chats, mail, shops, deliveries, college). The user switches each one on. */
    val SUGGESTED = listOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.google.android.apps.messaging",
        "com.samsung.android.messaging", "com.google.android.gm", "com.microsoft.office.outlook",
        "in.amazon.mShop.android.shopping", "com.flipkart.android", "com.myntra.android", "com.meesho.supply",
        "in.swiggy.android", "com.application.zomato", "com.zeptoconsumerapp", "com.grofers.customerapp",
        "com.google.android.apps.classroom", "com.linkedin.android", "com.instagram.android",
        "com.codefathers.knotdemo",
    )

    /** Banking and UPI apps: only ever checked for money coming back (untie), never turned into cards. */
    val MONEY_APPS = setOf(
        "com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm", "in.org.npci.upiapp",
        "com.sbi.lotusintouch", "com.sbi.SBIFreedomPlus", "com.csam.icici.bank.imobile", "com.snapwork.hdfc",
        "com.hdfcbank.payzapp", "com.axis.mobile", "com.msf.kbank.mobile", "com.bankofbaroda.mconnect",
        "com.infrasofttech.indianBank", "com.canarabank.mobility", "com.dreamplug.androidapp", "com.mobikwik_new",
        "in.amazon.mShop.android.shopping.pay",
    )

    /** Worth asking about: a promise with a date or an amount, that isn't a scam, an OTP or a plain note. */
    fun worth(d: Draft): Boolean {
        if (d.blockedReason != null) return false
        if (!d.type.promise || d.type == CardType.Note) return false
        if (d.due == null && d.amountPaise == null) return false
        // a confident rule, or a date that's clearly ahead
        return d.route.confident || d.due != null
    }

    fun read(text: String, at: LocalDateTime, pkg: String?, label: String?): Draft =
        Understand.quick(text, BaseTime(at, fromMessage = true), fromMe = false, sourcePackage = pkg, sourceLabel = label)

    // ---- which apps the user picked ----
    private const val PREFS = "spot"

    fun picked(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("apps", emptySet()).orEmpty()

    fun setPicked(context: Context, pkg: String, on: Boolean) {
        val now = picked(context).toMutableSet().apply { if (on) add(pkg) else remove(pkg) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("apps", now).apply()
    }

    /** Apps that posted something since the spotter was on, so the user can pick them too. */
    fun seen(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("seen", emptySet()).orEmpty()

    fun markSeen(context: Context, pkg: String) {
        val s = seen(context)
        if (pkg in s || s.size > 60) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("seen", s + pkg).apply()
    }
}
