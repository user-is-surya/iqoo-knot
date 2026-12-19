package com.codefathers.knot.act.agent

/**
 * Apps Knot knows the way into and out of. Anything else still works: the pilot reads the
 * screen, and cancelling falls back to Google Play's subscriptions page.
 */
data class KnownService(
    val name: String,
    val pkg: String,
    val signUpUrl: String,
    val logInUrl: String,
    /** Where the cancel button lives. Null: Google Play's page for [pkg]. */
    val cancelUrl: String?,
    /** Words a trial or auto-debit message about this service uses. */
    val words: List<String>,
)

object Services {
    val ALL = listOf(
        KnownService("Spotify", "com.spotify.music", "https://www.spotify.com/in-en/signup", "https://accounts.spotify.com/login",
            "https://www.spotify.com/in-en/account/subscription/", listOf("spotify")),
        KnownService("Netflix", "com.netflix.mediaclient", "https://www.netflix.com/signup", "https://www.netflix.com/login",
            "https://www.netflix.com/cancelplan", listOf("netflix")),
        KnownService("Amazon", "in.amazon.mShop.android.shopping",
            "https://www.amazon.in/ap/register?openid.return_to=https%3A%2F%2Fwww.amazon.in%2F&openid.assoc_handle=inflex&openid.mode=checkid_setup&openid.ns=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0&openid.claimed_id=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0%2Fidentifier_select&openid.identity=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0%2Fidentifier_select",
            "https://www.amazon.in/ap/signin?openid.return_to=https%3A%2F%2Fwww.amazon.in%2F&openid.assoc_handle=inflex&openid.mode=checkid_setup&openid.ns=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0&openid.claimed_id=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0%2Fidentifier_select&openid.identity=http%3A%2F%2Fspecs.openid.net%2Fauth%2F2.0%2Fidentifier_select",
            "https://www.amazon.in/gp/primecentral", listOf("amazon", "prime")),
        KnownService("JioHotstar", "in.startv.hotstar", "https://www.hotstar.com/in", "https://www.hotstar.com/in", null, listOf("hotstar", "jiohotstar")),
        KnownService("YouTube Premium", "com.google.android.youtube", "https://www.youtube.com/premium", "https://www.youtube.com/premium",
            "https://www.youtube.com/paid_memberships", listOf("youtube premium", "youtube")),
        KnownService("Swiggy", "in.swiggy.android", "https://www.swiggy.com", "https://www.swiggy.com", null, listOf("swiggy one", "swiggy")),
        KnownService("Zomato", "com.application.zomato", "https://www.zomato.com", "https://www.zomato.com", null, listOf("zomato gold", "zomato")),
        KnownService("IRCTC", "cris.org.in.prs.ima", "https://www.irctc.co.in/nget/profile/user-signup", "https://www.irctc.co.in/nget/train-search", null, listOf("irctc")),
        KnownService("SonyLIV", "com.sonyliv", "https://www.sonyliv.com", "https://www.sonyliv.com", null, listOf("sonyliv", "sony liv")),
        KnownService("Zee5", "com.graymatrix.did", "https://www.zee5.com", "https://www.zee5.com", null, listOf("zee5")),
        KnownService("LinkedIn", "com.linkedin.android", "https://www.linkedin.com/signup", "https://www.linkedin.com/login",
            "https://www.linkedin.com/premium/manage", listOf("linkedin premium", "linkedin")),
    )

    /** "spotify", "Sign me up on Netflix", "amazon prime" -> the service. */
    fun find(text: String): KnownService? {
        val t = text.lowercase()
        return ALL.flatMap { s -> s.words.map { it to s } }.sortedByDescending { it.first.length }.firstOrNull { (w, _) -> w in t }?.second
    }

    fun byPackage(pkg: String?): KnownService? = ALL.firstOrNull { it.pkg == pkg }

    fun playSubscriptions(pkg: String?): String =
        "https://play.google.com/store/account/subscriptions" + (pkg?.let { "?package=$it" } ?: "")
}
