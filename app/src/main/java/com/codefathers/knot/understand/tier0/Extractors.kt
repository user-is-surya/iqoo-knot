package com.codefathers.knot.understand.tier0

/** Something concrete found in the text, with where it was found. */
data class Entity(
    val kind: Kind,
    val value: String,
    val start: Int,
    val end: Int,
    /** Money in paise, so ₹1,249.50 is 124950. */
    val paise: Long? = null,
) {
    enum class Kind { Money, Pnr, UpiRef, UpiId, Ifsc, Gstin, OrderId, Phone, Email, Url, WifiName, WifiPassword, Otp, Aadhaar }

    /** Things we must never store or fill. */
    val sensitive: Boolean get() = kind == Kind.Otp || kind == Kind.Aadhaar
}

/** Instant, no-model extraction of the IDs, amounts and contacts in a message. */
object Extractors {

    fun extract(text: String): List<Entity> {
        val out = ArrayList<Entity>()
        val taken = BooleanArray(text.length)
        fun free(r: IntRange) = r.none { taken[it] }
        fun add(e: Entity) {
            out += e
            for (i in e.start until e.end) taken[i] = true
        }
        fun addGroup(m: MatchResult, g: Int, kind: Entity.Kind) {
            val r = m.groups[g]!!.range
            if (free(r)) add(Entity(kind, m.groups[g]!!.value, r.first, r.last + 1))
        }

        // structured and context-led IDs first, so the generic patterns can't steal their digits
        WIFI_QR.find(text)?.let { m ->
            addGroup(m, 1, Entity.Kind.WifiName)
            m.groups[2]?.let { addGroup(m, 2, Entity.Kind.WifiPassword) }
        }
        for (m in OTP_BEFORE.findAll(text)) addGroup(m, 1, Entity.Kind.Otp)
        for (m in OTP_AFTER.findAll(text)) addGroup(m, 1, Entity.Kind.Otp)
        for (m in AADHAAR.findAll(text)) addGroup(m, 1, Entity.Kind.Aadhaar)
        for (m in URL.findAll(text)) if (free(m.range)) add(Entity(Entity.Kind.Url, m.value.trimEnd('.', ',', ')'), m.range.first, m.range.first + m.value.trimEnd('.', ',', ')').length))
        for (m in UPI_ID.findAll(text)) if (free(m.range)) add(Entity(Entity.Kind.UpiId, m.value, m.range.first, m.range.last + 1))
        for (m in EMAIL.findAll(text)) if (free(m.range)) add(Entity(Entity.Kind.Email, m.value, m.range.first, m.range.last + 1))
        for (m in PNR.findAll(text)) addGroup(m, 1, Entity.Kind.Pnr)
        for (m in UPI_REF.findAll(text)) addGroup(m, 1, Entity.Kind.UpiRef)
        for (m in GSTIN.findAll(text)) if (free(m.range)) add(Entity(Entity.Kind.Gstin, m.value, m.range.first, m.range.last + 1))
        for (m in IFSC.findAll(text)) if (free(m.range)) add(Entity(Entity.Kind.Ifsc, m.value, m.range.first, m.range.last + 1))
        for (m in ORDER_LABELLED.findAll(text)) if (m.groupValues[1].any(Char::isDigit)) addGroup(m, 1, Entity.Kind.OrderId)
        for (m in ORDER_HASH.findAll(text)) addGroup(m, 1, Entity.Kind.OrderId)
        // Flipkart (OD + 10+ digits) and Amazon (3-7-7) order IDs are unmistakable on their own, in any language
        for (m in ORDER_SHAPED.findAll(text)) addGroup(m, 1, Entity.Kind.OrderId)
        if (WIFI_CONTEXT.containsMatchIn(text)) {
            for (m in WIFI_NAME.findAll(text)) addGroup(m, 1, Entity.Kind.WifiName)
            // "network CafeBrew_Guest, password ...": a bare name after "network"/"ssid" when a password is there too
            if (out.none { it.kind == Entity.Kind.WifiName } && WIFI_PASS_WORD.containsMatchIn(text)) for (m in WIFI_NAME_BARE.findAll(text)) addGroup(m, 1, Entity.Kind.WifiName)
            for (m in WIFI_PASS.findAll(text)) addGroup(m, 1, Entity.Kind.WifiPassword)
            // "password mango@1234", no "is" or ":" in between: only when it looks like a password
            if (out.none { it.kind == Entity.Kind.WifiPassword }) for (m in WIFI_PASS_BARE.findAll(text)) addGroup(m, 1, Entity.Kind.WifiPassword)
        }
        for (m in MONEY_BEFORE.findAll(text)) if (free(m.range)) money(m.groupValues[1], m)?.let(::add)
        for (m in MONEY_AFTER.findAll(text)) if (free(m.range)) money(m.groupValues[1], m)?.let(::add)
        for (m in MONEY_NATIVE.findAll(text)) if (free(m.range)) money(m.groupValues[1], m)?.let(::add)
        for (m in PHONE.findAll(text)) if (free(m.range)) add(Entity(Entity.Kind.Phone, m.value.trim(), m.range.first, m.range.last + 1))

        return out.sortedBy { it.start }
    }

    /** "1,249.50" -> 124950 paise. Accepts Indian (1,00,000) and western grouping. */
    fun toPaise(number: String): Long? {
        val clean = number.replace(",", "").replace(" ", "")
        if (clean.isEmpty() || clean.count { it == '.' } > 1) return null
        val parts = clean.split('.')
        val rupees = parts[0].toLongOrNull() ?: return null
        val frac = parts.getOrNull(1)?.let { if (it.length > 2) return null else it.padEnd(2, '0').toLong() } ?: 0
        return rupees * 100 + frac
    }

    fun formatRupees(paise: Long): String {
        val rupees = paise / 100
        val p = paise % 100
        val s = rupees.toString()
        // Indian grouping: last 3 digits, then groups of 2
        val grouped = if (s.length <= 3) s else {
            val head = s.dropLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + s.takeLast(3)
        }
        return "₹" + grouped + if (p != 0L) ".%02d".format(p) else ""
    }

    private fun money(number: String, m: MatchResult): Entity? {
        val paise = toPaise(number) ?: return null
        if (paise <= 0) return null
        return Entity(Entity.Kind.Money, m.value.trim(), m.range.first, m.range.last + 1, paise)
    }

    private const val NB = "(?<![\\p{L}\\p{N}])"
    private const val NA = "(?![\\p{L}\\p{N}])"
    private const val AMOUNT = "(\\d{1,3}(?:,\\d{2,3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)"

    private val MONEY_BEFORE = Regex("(?:₹|\\brs\\.?|\\binr)\\s?$AMOUNT$NA(?:\\s?/-)?", RegexOption.IGNORE_CASE)
    private val MONEY_AFTER = Regex("$NB$AMOUNT\\s?(?:rs\\.?|rupees?|rupaye|rupay|bucks|inr|/-)$NA", RegexOption.IGNORE_CASE)
    /** "200 ரூபாய்", "300 रुपये", "350 টাকা": the rupee word in Indian scripts, with its case endings. */
    private val MONEY_NATIVE = Regex("$NB$AMOUNT\\s?(?:ரூபாய்|ரூ\\.|रुपय|रुपए|रुपये|रु\\.|రూపాయ|రూ\\.|ರೂಪಾಯ|ರೂ\\.|രൂപ|টাকা|ટકા|ਰੁਪਏ)[\\p{L}\\p{M}]*")

    private val PNR = Regex("pnr(?:\\s*(?:no\\.?|number|#))?\\s*[:\\-]?\\s*(\\d{10})$NA", RegexOption.IGNORE_CASE)
    private val UPI_REF = Regex(
        "(?:upi|utr|rrn|ref(?:erence)?|txn|transaction)(?:\\s*(?:id|no\\.?|number|ref))?\\s*[:\\-#.]?\\s*(?:no\\.?\\s*)?(\\d{12})$NA",
        RegexOption.IGNORE_CASE,
    )
    private val AADHAAR = Regex("(?:aadhaa?r|uidai|\\buid)\\D{0,20}(\\d{4}\\s?\\d{4}\\s?\\d{4})$NA", RegexOption.IGNORE_CASE)
    private val IFSC = Regex("$NB[A-Z]{4}0[A-Z0-9]{6}$NA")
    private val GSTIN = Regex("$NB\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$NA")
    private val ORDER_LABELLED = Regex(
        "(?:order|booking|ticket|tracking|awb|complaint|case|request)\\s*(?:id|no\\.?|number|#)?\\s*[:#\\-]?\\s*#?([A-Z0-9][A-Z0-9\\-]{4,23})$NA",
        RegexOption.IGNORE_CASE,
    )
    private val ORDER_SHAPED = Regex("(?<![A-Za-z0-9])(OD\\d{10,}|\\d{3}-\\d{7}-\\d{7})(?![A-Za-z0-9])")
    private val WIFI_NAME_BARE = Regex("(?i)(?:network|ssid)\\s+(?!is\\b|name\\b|password\\b)([A-Za-z0-9_.\\-]{2,32})(?=[\\s,.;]|$)")
    private val WIFI_PASS_WORD = Regex("(?i)\\b(?:password|pass|pwd)\\b")
    private val ORDER_HASH = Regex("#([A-Z]{1,6}-?\\d{4,}|\\d{6,})$NA")
    private val OTP_BEFORE = Regex("(?:otp|one[\\s-]time password|verification code|security code)\\D{0,25}?(\\d{4,8})$NA", RegexOption.IGNORE_CASE)
    private val OTP_AFTER = Regex("$NB(\\d{4,8})\\s+is\\s+(?:your|the)\\s+(?:[\\p{L}.&'-]+\\s+){0,3}?(?:otp|one[\\s-]time|verification|login|security|sign[\\s-]?in|confirmation)\\s*(?:code|password|pin)?", RegexOption.IGNORE_CASE)
    private val PHONE = Regex("$NB(?:\\+91[\\s-]?|0)?[6-9]\\d{4}[\\s-]?\\d{5}$NA")
    // name@okaxis, 98765xxxxx@ybl: like an email but the handle has no dot
    private val UPI_ID = Regex("(?<![\\w.@-])[A-Za-z0-9._-]{2,64}@(?:ok)?[A-Za-z]{2,20}(?![\\w.@-])")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val URL = Regex("(?:https?://|www\\.)[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private val WIFI_QR = Regex("WIFI:(?:[^;]*;)*?S:([^;]+);(?:[^;]*;)*?(?:P:([^;]*);)?")
    private val WIFI_CONTEXT = Regex("wi-?fi|ssid|hotspot|network", RegexOption.IGNORE_CASE)
    private val WIFI_NAME = Regex("(?:ssid|wi-?fi(?:\\s*name)?|network(?:\\s*name)?)\\s*(?:is|:|-|=)\\s*(?:(?:name|ssid)\\s*(?:is|:|-|=)\\s*)?\"?([^\\s\",:]{2,32}+)(?![:=])", RegexOption.IGNORE_CASE)
    private val WIFI_PASS_BARE = Regex("(?:password|passwd|pwd|pass)\\s+\"?((?=[^\\s\",]*[\\d@#$%&*!_])[^\\s\",]{4,63})", RegexOption.IGNORE_CASE)
    private val WIFI_PASS = Regex("(?:password|passwd|pwd|pass(?:word)?|key)\\s*(?:is|:|-|=)\\s*\"?([^\\s\",]{4,63})", RegexOption.IGNORE_CASE)
}
