package com.codefathers.knot.understand

/** Cheap checks on what language a message is in, so we only offer a translation when it helps. */
object Lang {
    // common romanized Tamil / Hindi / Telugu / Malayalam / Kannada words in chats
    private val ROMAN = setOf(
        "naalaiku", "naalaikku", "nalaiku", "inniku", "innaiku", "enna", "venum", "sollu", "iruku", "irukku", "panniten", "pannu", "panren",
        "vaa", "vaanga", "poitu", "ku", "kku", "pannanum", "pannunga", "pannidu", "mudichiten", "varen", "varuven", "theriyum", "theriyala", "anupiten", "anuppu", "kudu", "kuduthuten", "illa", "seri", "da", "di", "machan", "romba", "konjam", "eppo", "enga",
        "kal", "parso", "aaj", "abhi", "hai", "hain", "nahi", "nahin", "kya", "kyu", "kaise", "karo", "karna", "karunga", "dena", "dedo", "bhej", "bhejo",
        "baje", "yaar", "bhai", "accha", "haan", "mein", "tum", "aap", "kab", "kahan", "jaldi",
        "repu", "ivvu", "cheppu", "ledu", "undi", "nale", "naale", "beku", "illi", "alli", "aagide", "naale", "nanna",
    )

    fun isNotEnglish(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        val nonLatin = letters.count { Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }
        if (nonLatin >= 3 && nonLatin * 5 >= letters.length) return true
        val words = Regex("[A-Za-z]+").findAll(text.lowercase()).map { it.value }.toList()
        if (words.isEmpty()) return false
        val hits = words.count { it in ROMAN }
        return hits >= 2 || (hits == 1 && words.size <= 6)
    }
}
