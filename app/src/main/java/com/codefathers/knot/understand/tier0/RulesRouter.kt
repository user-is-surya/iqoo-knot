package com.codefathers.knot.understand.tier0

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction

/** The rules' best guess, used instantly and as the fallback when the model is off or unsure. */
data class Route(
    val type: CardType,
    val direction: Direction,
    /** True when the rules are fairly sure; false means the model (or the user) should decide. */
    val confident: Boolean,
    val reason: String,
    /** An amount for an IOU written without a currency sign ("owe Arjun 300"), in paise. */
    val bareAmountPaise: Long? = null,
)

/**
 * Picks the card type and which way the promise points, from cue words in English, Tamil,
 * Hindi and their romanized mixes. [fromMe] is true when we know the user wrote the text,
 * false when someone else did, null when we can't tell.
 */
object RulesRouter {

    /** "Your refund has been credited": the money is already back (a receipt, not a promise). */
    fun alreadyBack(text: String): Boolean = text.lowercase().let { REFUND_DONE.containsMatchIn(it) && !STILL_COMING.containsMatchIn(it) }

    fun route(text: String, entities: List<Entity>, fromMe: Boolean?): Route {
        val t = text.lowercase()
        val has = { k: Entity.Kind -> entities.any { it.kind == k } }
        val firstPersonPromise = MY_PROMISE.containsMatchIn(t)
        val iSpeak = fromMe == true || (fromMe == null && I_TALK.containsMatchIn(t))

        // money owed between people comes first: "I owe Arjun 300", "you owe me 500". These are the
        // writer's words: when someone else wrote them ("I owe you 300" from Arjun) they point the other way.
        val theyWrote = fromMe == false
        OWE_ME.find(t)?.let {
            // "Arjun owes me" from someone else is between Arjun and them, not about the user
            val aboutUser = !theyWrote || !THIRD_PARTY_OWES.containsMatchIn(t)
            val dir = if (theyWrote) Direction.YouOwe else Direction.OwedToYou
            return Route(CardType.Iou, dir, aboutUser, "\"${it.value.trim()}\"", bareOrLoose(t, entities))
        }
        I_OWE.find(t)?.let {
            val dir = if (theyWrote) Direction.OwedToYou else Direction.YouOwe
            return Route(CardType.Iou, dir, true, "\"${it.value.trim()}\"", bareOrLoose(t, entities))
        }
        PAY_BACK.find(t)?.let {
            val dir = when (fromMe) { true -> Direction.YouOwe; false -> Direction.OwedToYou; null -> Direction.OwedToYou }
            return Route(CardType.Iou, dir, fromMe != null, "\"${it.value.trim()}\"", bareOrLoose(t, entities))
        }

        POLL.find(t)?.let { return Route(CardType.Poll, Direction.YouOwe, true, "a poll") }
        RENEWAL.find(t)?.let { return Route(CardType.Renewal, Direction.YouOwe, true, "a trial, renewal or return window") }
        // "your refund has been credited": the money is already back, that's a receipt, not a new promise
        if (REFUND_DONE.containsMatchIn(t) && !STILL_COMING.containsMatchIn(t)) return Route(CardType.Reference, Direction.None, true, "money already came back")
        REFUND.find(t)?.let { return Route(CardType.Refund, Direction.OwedToYou, true, "\"${it.value.trim()}\"") }

        // "I'll return your 500", "un 500 sunday tharen", "तुम्हारे 300 रुपये लौटा दूंगा": giving money back is an IOU, not a task
        if (GIVE_MONEY.containsMatchIn(t) && !BILL_ONLY.containsMatchIn(t)) {
            val amount = entities.firstOrNull { it.kind == Entity.Kind.Money }?.paise ?: looseAmount(t)
            if (amount != null) {
                val dir = when (fromMe) { true -> Direction.YouOwe; false -> Direction.OwedToYou; null -> if (iSpeak) Direction.YouOwe else Direction.OwedToYou }
                return Route(CardType.Iou, dir, fromMe != null, "money to be given back", amount.takeIf { entities.none { e -> e.kind == Entity.Kind.Money } })
            }
        }

        // a Wi-Fi password is unmistakable: check it before travel words ("5G" names, "home")
        if (has(Entity.Kind.WifiPassword) || (has(Entity.Kind.WifiName) && WIFI.containsMatchIn(t))) {
            return Route(CardType.Wifi, Direction.None, true, "Wi-Fi details")
        }
        if (has(Entity.Kind.Pnr) || TRAVEL.containsMatchIn(t)) return Route(CardType.Travel, Direction.None, true, "travel details")

        BILL.find(t)?.let { return Route(CardType.Bill, Direction.YouOwe, true, "\"${it.value.trim()}\"") }
        DELIVERY.find(t)?.let { return Route(CardType.Delivery, Direction.OwedToYou, true, "\"${it.value.trim()}\"") }
        // "can you call me back?" from someone else: the call is yours to make
        if (fromMe != true) CALL_ME.find(t)?.let { return Route(CardType.Callback, Direction.YouOwe, true, "\"${it.value.trim()}\"") }
        CALLBACK.find(t)?.let {
            val dir = if (iSpeak && fromMe == true) Direction.YouOwe else Direction.OwedToYou
            return Route(CardType.Callback, dir, true, "\"${it.value.trim()}\"")
        }

        // "I'll send the report by Monday", "naalaiku anupidren", "kal bhej dunga"
        if (firstPersonPromise) {
            val m = MY_PROMISE.find(t)!!.value.trim()
            return when (fromMe) {
                true -> Route(CardType.Task, Direction.YouOwe, true, "you promised \"$m\"")
                false -> Route(CardType.Task, Direction.OwedToYou, true, "they promised \"$m\"")
                null -> Route(CardType.Task, Direction.YouOwe, false, "a promise \"$m\" (who wrote it?)")
            }
        }
        ASKED_OF_ME.find(t)?.let { return Route(CardType.Task, Direction.YouOwe, true, "\"${it.value.trim()}\"") }
        THEY_WILL.find(t)?.let { return Route(CardType.Task, Direction.OwedToYou, false, "\"${it.value.trim()}\"") }

        EVENT.find(t)?.let { return Route(CardType.Event, Direction.None, true, "\"${it.value.trim()}\"") }
        WARRANTY.find(t)?.let { return Route(CardType.Warranty, Direction.None, true, "\"${it.value.trim()}\"") }
        DOCUMENT.find(t)?.let { return Route(CardType.Document, Direction.None, true, "\"${it.value.trim()}\"") }
        if (ADDRESS.containsMatchIn(t)) return Route(CardType.Place, Direction.None, false, "looks like an address")
        if (LIST.containsMatchIn(text)) return Route(CardType.List, Direction.None, false, "looks like a list")

        val ids = entities.filter { it.kind in REF_KINDS }
        if (ids.isNotEmpty()) return Route(CardType.Reference, Direction.None, true, "${ids.size} reference number${if (ids.size > 1) "s" else ""}")
        if (has(Entity.Kind.Phone) || has(Entity.Kind.Email)) return Route(CardType.Contact, Direction.None, false, "contact details")
        return Route(CardType.Note, Direction.None, false, "no clear cue")
    }

    private fun bareOrLoose(t: String, entities: List<Entity>): Long? =
        if (entities.any { it.kind == Entity.Kind.Money }) null else bare(t) ?: looseAmount(t)

    private fun bare(t: String): Long? = BARE_AMOUNT.find(t)?.groupValues?.get(1)?.let(Extractors::toPaise)

    /** A plain number that reads as money ("your 500"): 2 to 7 digits, not a time, date or phone number. */
    private fun looseAmount(t: String): Long? = LOOSE_AMOUNT.findAll(t).map { it.groupValues[1] }
        .firstOrNull { it.length in 2..7 }?.let(Extractors::toPaise)

    private val REF_KINDS = setOf(Entity.Kind.UpiRef, Entity.Kind.OrderId, Entity.Kind.Ifsc, Entity.Kind.Gstin)

    // \\p{M} too: an Indian-script letter is often followed by a vowel sign, which is a mark, not a letter
    private fun rx(vararg words: String) = Regex("(?<![\\p{L}\\p{M}])(?:" + words.joinToString("|") + ")(?![\\p{L}\\p{M}])")

    /** A word with Tamil endings stuck on: "கட்டணத்தை", "வகுப்புக்கு". */
    private const val TA = "[\\p{L}\\p{M}]*"
    /** A whole Tamil word before an ending ("சமர்ப்பி" + "க்கணும்"). */
    private const val W = "[\\p{L}\\p{M}]+"

    private val OWE_ME = rx("you owe me", "owes me", "u owe me", "you still owe", "enakku (?:tharanum|kudukkanum|kodukkanum)", "mujhe dene hai", "mere paise",
        "எனக்கு\\s*(?:[^.,!?\\n]{0,25}?\\s)?(?:தரணும்|தர வேண்டும்|கொடுக்கணும்|கொடுக்க வேண்டும்|திருப்பி தரணும்)", "கடன் கொடுத்த${TA}")
    private val I_OWE = rx("i owe", "i still owe", "i have to (?:pay|return|give) (?:back )?\\w+", "naan (?:tharanum|kudukkanum|kodukkanum)", "mujhe (?:dena|lautana) hai",
        "உனக்கு\\s*(?:[^.,!?\\n]{0,25}?\\s)?(?:தரணும்|தர வேண்டும்|கொடுக்கணும்|கொடுக்க வேண்டும்|திருப்பி தரணும்)", "உங்களுக்கு\\s*(?:[^.,!?\\n]{0,25}?\\s)?(?:தரணும்|தர வேண்டும்)", "கடன் வாங்கின${TA}")
    /** "owes me" with someone other than "you" in front: "Arjun owes me 300". */
    private val THIRD_PARTY_OWES = Regex("(?<![\\p{L}\\p{M}])(?!(?:you|u)\\s)[\\p{L}\\p{M}]+\\s+owes me(?![\\p{L}\\p{M}])")
    private val PAY_BACK = rx(
        "(?:i'?ll|i will|will) (?:pay|return|give) (?:you |it |the money |ur money |your money )?back", "pay (?:you|u) back",
        "return (?:your|ur|the) money", "(?:thirupi|thiruppi) (?:tharen|kudukaren|kudukkuren|tharuven)", "(?:wapas|vapas) (?:de dunga|kar dunga|dunga|de dungi|dungi)",
        "திருப்பி(?:த்)?\\s*(?:தருகிறேன்|தரேன்|தருவேன்|தர்றேன்|கொடுக்கிறேன்|கொடுக்கறேன்|கொடுப்பேன்|கொடுத்துடுறேன்|அனுப்புகிறேன்|அனுப்பறேன்|அனுப்புவேன்)",
    )
    private val RENEWAL = rx(
        "free trial (?:ends?|expires?|will end|is ending|ending)", "trial (?:period )?(?:ends?|expires?)", "auto[- ]?renew(?:s|al|ed)?",
        "renews? on", "will be (?:auto[- ]?)?(?:charged|debited|renewed)", "subscription (?:will )?renew", "next billing date",
        "autopay (?:mandate|of)", "return window (?:closes?|ends?)", "returnable (?:till|until|by)", "eligible for (?:return|replacement) (?:till|until)",
        "last date (?:to|for) (?:return|replacement)",
    )
    private val POLL = rx("select one or more", "select one", "view votes", "poll:", "vote here", "cast your vote")
    private val REFUND = rx("refund(?:ed|s)?", "reversal", "reversed", "will be credited", "credited back", "cashback", "money back",
        "ரீஃபண்ட்[\\p{L}\\p{M}]*", "ரீபண்ட்[\\p{L}\\p{M}]*", "பணம்.{0,40}திரும்ப", "திருப்பி(?:த்)?\\s*(?:அனுப்பப்படும்|தரப்படும்|செலுத்தப்படும்)", "வரவு வைக்கப்படும்", "கேஷ்பேக்${TA}", "रिफंड", "रिफ़ंड", "రీఫండ్[\\p{L}\\p{M}]*", "ರೀಫಂಡ್[\\p{L}\\p{M}]*", "ಮರುಪಾವತಿ[\\p{L}\\p{M}]*",
        "റീഫണ്ട്[\\p{L}\\p{M}]*", "রিফান্ড[\\p{L}\\p{M}]*", "reembolso", "remboursement", "rückerstattung", "erstattung")
    private val TRAVEL = rx("pnr", "ரயில்${TA}", "பேருந்து${TA}", "விமான${TA}", "பெர்த்${TA}", "berth", "coach [a-z]?\\d+", "boarding", "departure", "flight [a-z0-9]{2}\\s?\\d{2,4}", "train no", "bus ticket", "seat no")
    private val WIFI = rx("wi-?fi", "ssid", "hotspot")
    private val BILL = rx(
        "bill", "due date", "amount due", "pay by", "payment due", "last date to pay", "emi", "premium", "recharge", "dues?",
        "fee(?:s)? (?:due|payable)", "outstanding", "electricity", "eb bill", "rent",
        "கட்டண${TA}", "மின் கட்டண${TA}", "பில்", "பில்லு", "பில்லை", "பில்ல", "செலுத்தவும்", "செலுத்த வேண்டிய${TA}", "நிலுவை${TA}", "வாடகை${TA}",
        "தவணை${TA}", "ரீசார்ஜ்${TA}", "பிரீமியம்${TA}", "बिल", "बिजली", "బిల్లు", "ಬಿಲ್", "ബിൽ", "বিল", "factura", "facture", "rechnung",
    )
    private val DELIVERY = rx("out for delivery", "will be delivered", "deliver(?:ed|y)? (?:by|on|today|tomorrow)", "pick ?up", "shipped", "dispatched", "arriving", "will arrive", "arrive (?:in|by|on|today|tomorrow)", "llegará", "sera livré", "courier",
        "parcel", "package", "deliver (?:hoga|ho jayega|ho jaega|aagum|aaidum)", "டெலிவரி${TA}", "டெலிவர்${TA}", "பார்சல்${TA}",
        "வந்து சேரும்", "வந்துவிடும்", "கூரியர்${TA}", "அனுப்பப்பட்டது", "பிக்கப்${TA}", "डिलीवर[\\p{L}\\p{M}]*", "पार्सल", "డెలివరీ", "పార్సెల్",
        "ಡೆಲಿವರಿ", "ಪಾರ್ಸೆಲ್", "ഡെലിവറി", "പാഴ്സൽ", "ডেলিভারি", "পার্সেল", "zugestellt", "paket", "livré", "livraison", "entrega", "paquete")
    private val CALLBACK = rx("call (?:you|u) back", "callback", "call back", "get back to you", "will call", "will contact you", "reach out to you",
        "call (?:panren|pannuren|pannren|panna)", "call karunga", "call karungi", "call kar dunga", "phone karunga",
        "அழைக்கிறேன்", "கால் பண்றேன்", "அழைப்பேன்", "அழைப்பார்${TA}", "அழைப்போம்", "அழைக்கிறோம்", "கூப்பிடுறேன்", "கூப்பிடறேன்", "கூப்பிடுவேன்",
        "கூப்பிடுவார்${TA}", "போன் பண்றேன்", "போன் பண்ணுவேன்", "கால் பண்ணுவேன்", "தொடர்பு கொள்வோம்", "தொடர்பு கொள்வார்${TA}", "कॉल करूंगा", "फ़ोन करूंगा", "फोन करूंगा", "కాల్ చేస్తాను", "ఫోన్ చేస్తాను", "ಕರೆ ಮಾಡುತ್ತೇನೆ", "ವಾಪಸ್ ಕರೆ",
        "വിളിക്കാം", "തിരിച്ചു വിളിക്കാം", "ফোন করব", "কল করব", "te llamo", "je te rappelle", "rufe (?:dich|sie|ihn) (?:\\w+ )?zurück")
    private val MY_PROMISE = rx(
        "i'?ll", "i will", "i shall", "i'?m going to", "will do it", "let me (?:send|do|check|share)",
        // Tamil (romanized): first person future endings
        "\\w+(?:pannuren|panren|pannren|pannidren|anupuren|anupren|anupidren|anuppuren|tharen|thaaren|tharuven|kudukuren|kudukkuren|varen|vaaren|varuven|solren|solluren|mudichidren|seiren|seiyuren)",
        "(?:pannuren|panren|pannren|pannidren|anupuren|anupren|anupidren|anuppuren|tharen|thaaren|tharuven|kudukuren|kudukkuren|varen|vaaren|varuven|solren|solluren|mudichidren|seiren|seiyuren)",
        // Hindi (romanized): first person future
        "(?:kar|bhej|de|bata|aa|le|pahuncha|bana)(?: dunga| dungi|unga|ungi| lunga| lungi| doonga)", "karunga", "karungi", "bhejunga", "dunga", "dungi",
        // scripts
        "செய்கிறேன்", "அனுப்புகிறேன்", "தருகிறேன்", "வருகிறேன்",
        // Tamil first person present/future: -கிறேன் (written), -றேன் (spoken), -வேன் / -ப்பேன் (future); never -தேன்/-னேன் (past)
        "${W}(?:கிறேன்|றேன்|வேன்|ப்பேன்)", "करूंगा", "करूँगा", "भेजूंगा", "भेज दूंगा", "दूंगा", "दूँगा",
        "ఇస్తాను", "పంపిస్తాను", "చేస్తాను", "వస్తాను", "ಕೊಡುತ್ತೇನೆ", "ಕಳುಹಿಸುತ್ತೇನೆ", "ಮಾಡುತ್ತೇನೆ", "ಬರುತ್ತೇನೆ",
        "തരാം", "അയക്കാം", "ചെയ്യാം", "വരാം", "দেব", "পাঠাব", "করব", "আসব", "je te rembourse", "je vais", "te pago", "voy a", "ich werde",
    )
    private val I_TALK = rx("i'?ll", "i will", "i'?m", "naan", "main", "मैं", "நான்")
    private val ASKED_OF_ME = rx(
        "please (?:submit|send|complete|share|bring|pay|fill)", "submit (?:by|before)", "deadline", "last date", "due (?:by|on)",
        "kindly (?:submit|send|complete|share)", "don'?t forget to", "remember to", "submission",
        "can (?:you|u) (?:please )?(?:submit|send|complete|share|bring|pay|finish|do)", "could (?:you|u) (?:please )?(?:submit|send|complete|share|bring|finish)",
        // must-do endings: Tanglish -anum, Hindi -dena / -na hai, then the scripts
        "[\\p{L}\\p{M}]+(?:pannanum|anuppanum|mudikkanum|kodukkanum|submit pannanum)", "(?:submit|send|finish|complete) pannanum",
        "(?:bhej|kar|de|jama kar) (?:dena|do)", "(?:bhejna|karna|dena|jama karna) hai",
        "[\\p{L}\\p{M}]+(?:க்கணும்|கணும்|ணும்|க்க வேண்டும்)", "${W}(?:க்க|ப்ப|த்த|ட்ட|ய|ர)\\s*வேண்டும்", "மறக்காத${TA}", "கடைசி (?:தேதி|நாள்)${TA}", "भेज देना", "कर देना", "जमा करना है", "भेजना है", "[\\p{L}\\p{M}]+ాలి",
        "[\\p{L}\\p{M}]+ಬೇಕು", "[\\p{L}\\p{M}]+ക്കണം", "(?:দিতে|করতে|পাঠাতে) হবে", "أرسل", "envía", "envoie", "schick",
    )
    private val THEY_WILL = rx("we will", "we'?ll", "will be (?:sent|shared|processed|resolved|done)", "will reach you", "will update you",
        "${W}(?:ப்போம்|வோம்)", "${W}ப்படும்")
    private val REFUND_DONE = rx("has been credited", "have been credited", "was credited", "is credited", "credited to your (?:account|a/c|card|bank)", "refunded successfully", "successfully refunded")
    private val STILL_COMING = rx("will", "within", "in \\d+(?:\\s*-\\s*\\d+)? (?:working |business )?days?", "expected", "by \\d", "shortly")
    private val CALL_ME = rx("call me back", "call me", "give me a call", "ring me")
    private val EVENT = rx(
        "meeting", "meet", "meetup", "meet-up", "lunch", "dinner", "get together", "get-together", "review", "அப்பாயிண்ட்மெண்ட்${TA}", "अपॉइंटमेंट", "party", "function", "wedding", "marriage", "reception", "event", "venue", "class", "lecture", "exam", "interview",
        "webinar", "seminar", "workshop", "match", "show", "concert", "appointment", "invite", "invitation", "celebration", "hackathon",
        "திருமண[\\p{L}\\p{M}]*", "வரவேற்பு${TA}", "கூட்ட${TA}", "மீட்டிங்${TA}", "விழா${TA}", "நிகழ்ச்சி${TA}", "சந்திப்பு${TA}", "தேர்வு${TA}", "பரீட்சை${TA}",
        "வகுப்பு${TA}", "கிளாஸ்${TA}", "பார்ட்டி${TA}", "பிறந்தநாள்${TA}", "நிச்சயதார்த்த${TA}", "விருந்து${TA}", "நேர்காணல்${TA}", "இன்டர்வியூ${TA}", "शादी", "रिसेप्शन", "मीटिंग", "पार्टी", "समारोह",
        "పెళ్లి", "రిసెప్షన్", "మీటింగ్", "ఫంక్షన్", "ಮದುವೆ", "ಆರತಕ್ಷತೆ", "ಮೀಟಿಂಗ್", "ಸಮಾರಂಭ", "കല്യാണം", "പരിപാടി", "മീറ്റിംഗ്",
        "বিয়ে[\\p{L}\\p{M}]*", "রিসেপশন", "মিটিং", "অনুষ্ঠান", "reunión", "réunion", "fiesta", "boda", "fête", "treffen", "feier",
    )
    private val WARRANTY = rx("warranty", "guarantee", "invoice", "tax invoice", "உத்தரவாத${TA}", "வாரண்டி${TA}")
    private val DOCUMENT = rx("hall ticket", "admit card", "e-?ticket", "certificate", "marksheet", "receipt", "statement", "ஹால் டிக்கெட்${TA}", "சான்றிதழ்${TA}", "ரசீது${TA}", "மதிப்பெண் பட்டியல்${TA}")
    private val ADDRESS = rx("(?<!\\d)\\d{6}(?!\\d)", "road", "street", "nagar", "colony", "layout", "cross", "main road", "opp(?:osite)?", "near", "landmark", "floor",
        "தெரு${TA}", "சாலை${TA}", "நகர்", "அருகில்", "எதிரில்", "மாடி${TA}")
    private val LIST = Regex("(?m)(?:^\\s*(?:[-*•]|\\d+[.)])\\s+\\S.*\\n?){3,}")
    private val GIVE_MONEY = rx(
        "return(?:s|ing)? (?:your|ur|the|my|it|\\d)", "give (?:it )?back", "give (?:you|u)", "pay (?:you|u)", "transfer", "send (?:you|u)",
        "tharen", "thaaren", "tharuven", "tharren", "kudukuren", "kudukkuren", "anupuren", "anupren", "anuppuren",
        "de dunga", "de dungi", "dunga", "dungi", "lauta[\\p{L}\\p{M}]*", "wapas", "vapas",
        "திருப்பி", "திருப்பித்", "தருகிறேன்", "தரேன்", "தருவேன்", "தர்றேன்", "கொடுக்கிறேன்", "கொடுப்பேன்", "லௌட்டா", "लौटा[\\p{L}\\p{M}]*", "वापस", "दे दूंगा", "दे दूँगा", "తిరిగి", "ఇస్తాను", "ವಾಪಸ್", "ಕೊಡುತ್ತೇನೆ",
        "തിരികെ", "തിരിച്ച്", "തരാം", "ফেরত", "দেব", "rembourse[\\p{L}\\p{M}]*", "devuelvo", "devolveré", "zurück",
    )
    /** A bill to pay isn't money given back between people. */
    private val BILL_ONLY = rx("bill", "recharge", "emi", "premium", "invoice", "बिल", "பில்", "கட்டண${TA}", "வாடகை${TA}", "தவணை${TA}", "బిల్లు", "ಬಿಲ್", "ബിൽ", "বিল")
    private val LOOSE_AMOUNT = Regex("(?<![\\d:/.,-])(\\d{2,7})(?![\\d:/.,]|\\s*(?:am|pm|baje|மணி|बजे|గంట|ಗಂಟೆ|മണി|টা|th|st|nd|rd|ஆம்|-ஆம்|ம் தேதி|வது|தேதி))")

    private val BARE_AMOUNT = Regex("(?:owe|owes|pay|return|give|tharanum|dena|dene)\\D{0,20}?(\\d{2,7})(?!\\d|,\\d)")
}
