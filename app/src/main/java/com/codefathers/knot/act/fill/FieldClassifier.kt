package com.codefathers.knot.act.fill

/** What a form box asks for, as far as Knot Fill is concerned. */
enum class Slot(val label: String) {
    Name("name"), FirstName("first name"), LastName("last name"), Email("email"), Phone("phone"), Dob("date of birth"),
    College("college"), Roll("roll number"), Address("address"), City("city"), State("state"), Pincode("pincode"),
    Company("company"), JobTitle("job title"),
    /** Never filled: passwords, OTPs, PINs, card, bank, Aadhaar and PAN numbers. */
    Blocked("blocked"),
}

/** Everything a form box tells us about itself (native views and web pages alike). */
data class FieldInfo(
    val autofillHints: List<String> = emptyList(),
    val idEntry: String? = null,
    val hint: String? = null,
    /** The text just above or beside the box, when there is one. */
    val label: String? = null,
    val inputType: Int = 0,
    /** Web pages: name, id, type, autocomplete, placeholder, aria-label. */
    val html: Map<String, String> = emptyMap(),
    val contentDescription: String? = null,
)

/**
 * Works out what a form box wants from its hints, id, placeholder and label, in English and the
 * usual Indian form words ("register no", "pincode", "naam"). Anything that smells of a secret is
 * [Slot.Blocked], and that check runs before everything else except the postal "pin code".
 */
object FieldClassifier {

    fun classify(f: FieldInfo): Slot? {
        // 1. what the app or page says outright
        val declared = (f.autofillHints + listOfNotNull(f.html["autocomplete"])).flatMap { it.lowercase().split(' ') }
        for (h in declared) byHint(h)?.let { return it }
        if (isPasswordType(f.inputType) || f.html["type"]?.lowercase() == "password") return Slot.Blocked

        // 2. what it looks like
        val signal = listOfNotNull(f.idEntry?.let(::words), f.hint, f.label, f.contentDescription,
            f.html["name"]?.let(::words), f.html["id"]?.let(::words), f.html["placeholder"], f.html["aria-label"])
            .joinToString(" | ").lowercase()
        if (signal.isNotBlank()) {
            if (PINCODE.containsMatchIn(signal)) return Slot.Pincode
            if (BLOCK.containsMatchIn(signal)) return Slot.Blocked
            // a parent's mobile or a guardian's email isn't yours
            if (SOMEONE_ELSE.containsMatchIn(signal)) return null
            if (COMPANY.containsMatchIn(signal)) return Slot.Company
            if (JOB.containsMatchIn(signal)) return Slot.JobTitle
            if (EMAIL.containsMatchIn(signal)) return Slot.Email
            if (PHONE.containsMatchIn(signal)) return Slot.Phone
            if (DOB.containsMatchIn(signal)) return Slot.Dob
            if (COLLEGE.containsMatchIn(signal)) return Slot.College
            if (ROLL.containsMatchIn(signal)) return Slot.Roll
            if (FIRST.containsMatchIn(signal)) return Slot.FirstName
            if (LAST.containsMatchIn(signal)) return Slot.LastName
            if (NAME.containsMatchIn(signal)) return Slot.Name
            if (CITY.containsMatchIn(signal)) return Slot.City
            if (STATE.containsMatchIn(signal)) return Slot.State
            if (ADDRESS.containsMatchIn(signal)) return Slot.Address
        }

        // 3. the keyboard it asks for
        val cls = f.inputType and 0xf
        val variation = f.inputType and 0xff0
        if (cls == 1 && (variation == 0x20 || variation == 0xd0)) return Slot.Email
        if (cls == 3) return Slot.Phone
        when (f.html["type"]?.lowercase()) { "email" -> return Slot.Email; "tel" -> return Slot.Phone }
        return null
    }

    private fun byHint(h: String): Slot? = when (h) {
        "password", "newpassword", "new-password", "current-password", "smsotpcode", "one-time-code",
        "creditcardnumber", "creditcardsecuritycode", "creditcardexpirationdate", "cc-number", "cc-csc", "cc-exp",
        "creditcardexpirationmonth", "creditcardexpirationyear", "cc-exp-month", "cc-exp-year" -> Slot.Blocked
        "emailaddress", "email" -> Slot.Email
        "phone", "phonenumber", "phonenational", "tel", "tel-national", "phonenumberdevice" -> Slot.Phone
        "name", "personname" -> Slot.Name
        "persongivenname", "given-name" -> Slot.FirstName
        "personfamilyname", "family-name" -> Slot.LastName
        "postalcode", "postal-code" -> Slot.Pincode
        "postaladdress", "streetaddress", "street-address", "address-line1", "extendedaddress" -> Slot.Address
        "addresslocality", "address-level2" -> Slot.City
        "addressregion", "address-level1" -> Slot.State
        "birthdatefull", "bday" -> Slot.Dob
        "organization", "organization-title" -> if (h == "organization") Slot.Company else Slot.JobTitle
        else -> null
    }

    private fun isPasswordType(t: Int): Boolean {
        val cls = t and 0xf
        val variation = t and 0xff0
        return (cls == 1 && (variation == 0x80 || variation == 0x90 || variation == 0xe0)) || (cls == 2 && variation == 0x10)
    }

    /** "et_roll_no" or "rollNo" -> "et roll no" / "roll no". */
    private fun words(id: String) = id.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').replace('-', ' ')

    private fun rx(vararg p: String) = Regex(p.joinToString("|"))

    private val PINCODE = rx("\\bpin ?code\\b", "\\bpincode\\b", "\\bpostal\\b", "\\bzip\\b", "\\bpost code\\b")
    private val BLOCK = rx(
        "password", "passwd", "\\bpass ?code\\b", "\\bpin\\b", "\\bmpin\\b", "\\botp\\b", "one.?time", "verification code",
        "\\bcvv\\b", "\\bcvc\\b", "card ?(?:no|num|number)", "credit", "debit", "expiry", "aadh?aa?r", "\\bpan\\b",
        "account ?(?:no|num|number)", "\\bifsc\\b", "\\bcaptcha\\b", "security (?:code|answer|question)", "secret",
    )
    private val EMAIL = rx("e-?mail", "mail id", "\\bmail\\b")
    private val PHONE = rx("phone", "mobile", "contact ?(?:no|num|number)", "whatsapp", "\\btel\\b", "\\bcell\\b", "\\bmob\\b")
    private val DOB = rx("\\bdob\\b", "d\\.o\\.b", "date of birth", "birth ?date", "birthday", "\\bborn\\b")
    private val SOMEONE_ELSE = rx("father", "mother", "parent", "guardian", "nominee", "spouse", "emergency", "reference", "\\buser ?name\\b", "\\blogin\\b", "company (?:phone|email|address)")
    private val COMPANY = rx("\\bcompany\\b", "organi[sz]ation", "\\bemployer\\b", "workplace", "\\bfirm\\b")
    private val JOB = rx("job ?title", "designation", "occupation", "\\bposition\\b", "\\bprofession\\b")
    private val COLLEGE = rx("college", "universit", "institut", "\\bschool\\b")
    private val ROLL = rx("\\broll\\b", "regist(?:er|ration) ?(?:no|num|number)", "\\breg\\.? ?no\\b", "enrol+ment", "student ?id", "\\busn\\b", "admission ?(?:no|number)", "\\bprn\\b")
    private val FIRST = rx("first ?name", "given ?name", "\\bfname\\b", "\\bfirst\\b")
    private val LAST = rx("last ?name", "surname", "family ?name", "\\blname\\b")
    private val NAME = rx("\\bname\\b", "\\bnaam\\b", "\\bpeyar\\b", "full ?name", "\\bnom\\b")
    private val CITY = rx("\\bcity\\b", "\\btown\\b", "\\bdistrict\\b")
    private val STATE = rx("\\bstate\\b")
    private val ADDRESS = rx("address", "\\bstreet\\b", "\\bhouse\\b", "\\bflat\\b", "\\blocality\\b", "\\barea\\b", "door no")
}
