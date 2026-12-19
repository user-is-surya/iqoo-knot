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

    // Tamil, Hindi, Telugu, Kannada, Malayalam, Bengali, then romanised
    private const val UPDATE = "புதுப்பி|அப்டேட்|अपडेट|अद्यतन|అప్‌?డేట్|ನವೀಕರಿಸ|ಅಪ್‌?ಡೇಟ್|അപ്‌?ഡേറ്റ്|പുതുക്ക|আপডেট|update kar|update pannu"
    private const val ACCOUNT = "கணக்கு|அக்கவுண்ட்|खाता|खाते|अकाउंट|ఖాతా|అకౌంట్|ಖಾತೆ|ಅಕೌಂಟ್|അക്കൗണ്ട്|ഖാത|অ্যাকাউন্ট|account|khata|a/c|सिम|சிம்"
    private const val BLOCK = "முடக்க|பிளாக்|நிறுத்தப்படும்|ब्लॉक|बंद (?:कर दिया|हो) जाएगा|निलंबित|బ్లాక్|నిలిపివేయ|ಬ್ಲಾಕ್|ಸ್ಥಗಿತ|ബ്ലോക്ക്|മരവിപ്പി|ব্লক|বন্ধ (?:হয়ে|করে) (?:যাবে|দেওয়া হবে)|block ho|band ho jayega|block aagi|block aayidum"
    private const val PRIZE = "பரிசு.{0,30}(?:வென்ற|விழுந்த)|லாட்டரி|இனாம்|इनाम|लॉटरी|बधाई हो.{0,40}जीत|బహుమతి.{0,30}గెల|లాటరీ|ಬಹುಮಾನ.{0,30}ಗೆದ್ದ|ಲಾಟರಿ|സമ്മാനം.{0,30}(?:നേടി|ലഭിച്ചു)|ലോട്ടറി|পুরস্কার.{0,30}জিত|লটারি|inaam|lottery jeet|jeeta hai"
    private const val CLICK = "கிளிக் செய்|லிங்க்கை|லிங்கை|लिंक पर क्लिक|क्लिक करें|ఈ లింక్|క్లిక్ చేయ|ಕ್ಲಿಕ್ ಮಾಡಿ|ಲಿಂಕ್|ക്ലിക്ക് ചെയ്യ|ലിങ്ക്|ক্লিক করুন|লিংকে|click karo|link pe click|link ah click"
    private const val RUSH = "உடனே|உடனடியாக|तुरंत|फ़ौरन|ఉన్నపళంగా|వెంటనే|ತಕ್ಷಣ|ഉടൻ|ഉടനെ|অবিলম্বে|এখনই|turant|udane|udanadi"

    private val SIGNS = listOf(
        Sign(rx("kyc (?:is )?(?:expired|pending|update|not updated|suspended)", "update (?:your )?kyc", "re-?kyc", "complete (?:your )?kyc"), 2, "asks you to update KYC through a message"),
        Sign(rx("(?:account|a/c|card|wallet|sim|number) (?:will be |has been |is )?(?:blocked|suspended|deactivated|frozen|closed)", "blocked (?:today|tonight|within)"), 2, "threatens to block your account"),
        Sign(rx("(?:electricity|power|bijli|eb) (?:connection )?(?:will be )?(?:disconnected|cut)", "disconnected tonight", "previous month bill (?:was )?not updated"), 2, "threatens to cut your power"),
        Sign(rx("\\b(?:you have |you've )?won\\b(?!')", "lottery", "lucky draw", "prize (?:money)?", "congratulations.{0,40}(?:selected|winner)", "kbc"), 2, "says you won a prize"),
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

        // the same shapes in Indian languages, native script and romanised
        Sign(rx("kyc.{0,40}(?:$UPDATE)", "(?:$UPDATE).{0,25}kyc"), 2, "asks you to update KYC through a message"),
        Sign(rx("(?:$ACCOUNT).{0,40}(?:$BLOCK)"), 2, "threatens to block your account"),
        Sign(rx(PRIZE), 2, "says you won a prize"),
        Sign(rx(CLICK), 1, "pushes you to click a link"),
        Sign(rx(RUSH), 1, "rushes you"),
        Sign(rx("otp (?:share|bhej|bata|de do|sollunga|anuppu)", "ஓடிபி.{0,20}(?:சொல்|அனுப்பு|பகிர்)", "ओटीपी.{0,20}(?:बताएं|बताओ|भेजें|शेयर)"), 3, "asks for an OTP or PIN"),
        // "OTP" in Latin letters inside a native-script sentence: "వచ్చిన OTP చెప్పండి", "OTP ಹೇಳಿ"
        Sign(rx("(?:otp|ஓடிபி|ओटीपी|ఓటీపీ|ಒಟಿಪಿ|ഒടിപി|ওটিপি).{0,25}(?:சொல்லுங்க|சொல்லுங்கள்|அனுப்புங்க|बताइए|बताओ|చెప్పండి|చెప్పు|పంపండి|ಹೇಳಿ|ಕಳುಹಿಸಿ|പറയൂ|പറയുക|അയക്കൂ|বলুন|পাঠান|শেয়ার করুন)"), 3, "asks for an OTP or PIN"),

        // power cut threats in Indian languages ("previous month bill not updated, power cut tonight")
        Sign(rx(
            "மின் இணைப்பு.{0,20}துண்டிக்கப்படும்", "மின்சாரம்.{0,20}துண்டிக்கப்படும்", "करंट कट|बिजली.{0,30}(?:काट दी जाएगी|काट दिया जाएगा|कट जाएगी)",
            "విద్యుత్.{0,30}(?:నిలిపివేయబడుతుంది|కట్ చేయబడుతుంది)", "ವಿದ್ಯುತ್.{0,30}(?:ಕಡಿತಗೊಳಿಸಲಾಗುವುದು|ಸ್ಥಗಿತಗೊಳಿಸಲಾಗುವುದು)",
            "വൈദ്യുതി.{0,30}(?:വിച്ഛേദിക്കും|വിച്ഛേദിക്കപ്പെടും)", "বিদ্যুৎ.{0,30}(?:বিচ্ছিন্ন করা হবে|কেটে দেওয়া হবে)",
            "bijli.{0,40}(?:kaat|kat|cut) (?:diya|di|kar diya) jaye?ga", "current cut aagum", "eb connection cut",
        ), 2, "threatens to cut your power"),
        // parcel held, pay a small fee
        Sign(rx(
            "पार्सल.{0,30}(?:रुका|रोका गया|होल्ड)", "பார்சல்.{0,30}(?:நிறுத்தி வைக்கப்பட்|நிலுவையில்)", "పార్సెల్.{0,30}(?:నిలిపివేయబడింది|ఆగిపోయింది)",
            "ಪಾರ್ಸೆಲ್.{0,30}(?:ತಡೆಹಿಡಿಯಲಾಗಿದೆ)", "പാഴ്സൽ.{0,30}(?:തടഞ്ഞുവെച്ചിരിക്കുന്നു)", "পার্সেল.{0,30}(?:আটকে)", "parcel.{0,20}(?:ruka|atka) hua",
        ), 2, "says a parcel is stuck and wants money or details"),
        // "digital arrest": fake police or CBI on a video call
        Sign(rx(
            "digital arrest", "डिजिटल अरेस्ट",
            "(?:police|cbi|ncb|customs|cyber ?crime|crime branch|पुलिस|सीबीआई|போலீஸ்|காவல்துறை|పోలీస్|ಪೊಲೀಸ್|പോലീസ്|পুলিশ)" +
                ".{0,80}(?:arrest|warrant|गिरफ्तार|वारंट|கைது|அரெஸ்ட்|అరెస్ట్|ಬಂಧಿಸ|ಅರೆಸ್ಟ್|അറസ്റ്റ്|গ্রেফতার)",
            "(?:drugs?|ड्रग्स|போதைப்பொருள்|డ్రగ్స్|ಡ್ರಗ್ಸ್|മയക്കുമരുന്ന്|মাদক).{0,40}(?:found|मिले|கண்டுபிடி|దొరికాయి|ಸಿಕ್ಕಿವೆ|കണ്ടെത്തി|পাওয়া গেছে)",
        ), 3, "pretends to be police and threatens arrest"),
        Sign(rx("किसी को (?:मत|न) बताएं", "யாரிடமும் சொல்லாதீர்கள்", "ఎవరికీ చెప్పవద్దు", "ಯಾರಿಗೂ ಹೇಳಬೇಡಿ", "ആരോടും പറയരുത്", "কাউকে বলবেন না", "don'?t tell anyone"), 1, "tells you to keep it secret"),
        // easy money for simple tasks
        Sign(rx(
            "videos? like (?:panna|pannunga|karo|karna|karke|cheyandi)", "daily ₹?\\s?\\d[\\d,]* (?:earn|sampadhikkalam|sampadikkalam|kamao|kamaye)",
            "घर बैठे.{0,40}(?:कमाएं|कमाइए|कमाओ)", "रोज़?ाना ₹?\\s?\\d[\\d,]* कमाएं", "வீட்டிலிருந்தே.{0,40}சம்பாதி", "தினமும் ₹?\\s?\\d[\\d,]*.{0,10}சம்பாதி",
            "ఇంటి నుండే.{0,40}సంపాదించ", "ಮನೆಯಿಂದಲೇ.{0,40}ಗಳಿಸಿ", "വീട്ടിലിരുന്ന്.{0,40}സമ്പാദിക്ക", "ঘরে বসে.{0,40}আয় করুন",
        ), 3, "offers easy money for simple tasks"),
        // reward points "expiring today", a refund that needs a click
        Sign(rx(
            "reward points?.{0,40}(?:expir|redeem)", "रिवॉर्ड पॉइंट.{0,40}(?:समाप्त|एक्सपायर|रिडीम)", "ரிவார்டு பாயிண்ட்.{0,40}(?:காலாவதி|ரிடீம்)",
            "రివార్డ్ పాయింట్.{0,40}(?:గడువు|రీడీమ్)", "ರಿವಾರ್ಡ್ ಪಾಯಿಂಟ್.{0,40}(?:ಮುಕ್ತಾಯ|ರಿಡೀಮ್)", "റിവാർഡ് പോയിന്റ്.{0,40}(?:കാലഹരണ|റിഡീം)", "রিওয়ার্ড পয়েন্ট.{0,40}(?:মেয়াদ|রিডিম)",
        ), 2, "says your reward points are about to lapse"),
        Sign(rx("\\b(?:income ?tax|it|gst|electricity) refund.{0,80}(?:verify|click|claim|update (?:your )?(?:bank|account))", "आयकर रिफंड.{0,60}(?:क्लिक|सत्यापित|क्लेम)"), 2, "promises a refund if you click and give details"),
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
