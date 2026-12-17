package com.codefathers.knot.understand

/** Why a message looks like a scam, in plain words, and how sure we are. */
data class ScamVerdict(val reasons: List<String>, val score: Int) {
    val isScam get() = score >= 3
}

/**
 * Scam guard. Indian SMS and WhatsApp scams follow a few shapes: fake KYC or blocked-account
 * alerts, power cut threats, prizes, parcel fees, "refund" links, OTP or screen-share requests.
 * Each sign adds to a score; a link or a request for a code on top of a scare makes it a scam.
 */
object Scam {
    private data class Sign(val rx: Regex, val points: Int, val why: String)

    private fun rx(vararg w: String) = Regex("(?i)(" + w.joinToString("|") + ")")

    private val SIGNS = listOf(
        Sign(rx("kyc (?:is )?(?:expired|pending|update|not updated|suspended)", "update (?:your )?kyc", "re-?kyc", "complete (?:your )?kyc"), 2, "asks you to update KYC through a message"),
        Sign(rx("(?:account|a/c|card|wallet|sim|number) (?:will be |has been |is )?(?:blocked|suspended|deactivated|frozen|closed)", "blocked (?:today|tonight|within)"), 2, "threatens to block your account"),
        Sign(rx("(?:electricity|power|bijli|eb) (?:connection )?(?:will be )?(?:disconnected|cut)", "disconnected tonight", "previous month bill (?:was )?not updated"), 2, "threatens to cut your power"),
        Sign(rx("(?:you have |you've )?won", "lottery", "lucky draw", "prize (?:money)?", "congratulations.{0,40}(?:selected|winner)", "kbc"), 2, "says you won a prize"),
        Sign(rx("pan (?:card )?(?:is )?(?:blocked|inactive|not linked)", "aadhaa?r (?:is )?(?:blocked|suspended|not linked)", "link (?:your )?(?:pan|aadhaa?r) (?:immediately|now|today)"), 2, "scares you about PAN or Aadhaar"),
        Sign(rx("parcel (?:is )?(?:on hold|held|returned|pending)", "customs (?:fee|duty|charge)", "delivery (?:failed|attempt failed).{0,40}(?:click|update|pay)", "address (?:is )?incomplete"), 2, "says a parcel is stuck and wants money or details"),
        Sign(rx("work from home.{0,40}(?:earn|daily)", "earn ₹?\\s?\\d+.{0,20}(?:daily|per day|per task)", "lik(?:e|ing) (?:youtube |insta(?:gram)? )?(?:videos|posts|reviews)", "part[- ]time job.{0,30}(?:daily|salary)"), 3, "offers easy money for simple tasks"),
        Sign(rx("share (?:the |your )?(?:otp|code|pin)", "tell (?:me )?the otp", "otp (?:sent|received) (?:to you|by mistake)", "send (?:me )?the otp"), 3, "asks for an OTP or PIN"),
        Sign(rx("anydesk", "teamviewer", "quick ?support", "screen ?share"), 3, "asks you to install a screen sharing app"),
        Sign(rx("\\.apk\\b", "install (?:this|the) app"), 2, "asks you to install an app from a link"),
        Sign(rx("bit\\.ly/", "tinyurl\\.com/", "is\\.gd/", "cutt\\.ly/", "rb\\.gy/", "t\\.ly/", "shorturl\\.at/"), 2, "hides where its link goes"),
        Sign(rx("click (?:here|the link|below|on the link)", "tap (?:here|the link)", "visit (?:the )?link", "open (?:the )?link"), 1, "pushes you to click a link"),
        Sign(rx("immediately", "urgent(?:ly)?", "within 24 ?h(?:ou)?rs", "today itself", "last warning", "final notice", "tonight at \\d"), 1, "rushes you"),
        Sign(rx("call (?:this|our|the) (?:number|officer|executive)", "contact (?:our )?(?:officer|executive) (?:at|on)"), 1, "asks you to call an unknown number"),
        Sign(rx("pay ₹?\\s?\\d+ (?:to|for) (?:activate|unlock|release|verify)", "processing fee", "registration fee"), 2, "asks for a fee to release something"),
    )
    private val LINK = Regex("(?i)(https?://\\S+|www\\.\\S+|\\b[a-z0-9-]+\\.(?:in|com|xyz|top|info|online|site|live|click|link)/\\S*)")

    fun check(text: String): ScamVerdict {
        val hits = SIGNS.filter { it.rx.containsMatchIn(text) }
        var score = hits.sumOf { it.points }
        val reasons = hits.map { it.why }.toMutableList()
        // a scare plus a link is the classic shape
        if (LINK.containsMatchIn(text) && hits.any { it.points >= 2 }) { score += 1; if ("pushes you to click a link" !in reasons) reasons += "has a link to act on" }
        return ScamVerdict(reasons.distinct(), score)
    }
}
