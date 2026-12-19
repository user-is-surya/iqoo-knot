package com.codefathers.knot.understand.tier0

/**
 * Every ID, amount, phone number and name a model gives us must be traceable to the source
 * text. Anything that isn't is dropped, and the field is left for the user to fill.
 */
object Grounding {

    /** Exact or normalised match: case, spaces, dashes, commas and currency marks don't matter. */
    fun isGrounded(value: String, source: String): Boolean {
        val v = norm(value)
        if (v.isEmpty()) return false
        return norm(source).contains(v)
    }

    /** An amount is grounded when the same number of paise appears as money in the source. */
    fun amountGrounded(paise: Long, source: String, sourceEntities: List<Entity>? = null): Boolean {
        val ents = sourceEntities ?: Extractors.extract(source)
        if (ents.any { it.kind == Entity.Kind.Money && it.paise == paise }) return true
        // bare numbers count too ("owe Arjun 300")
        val rupees = paise / 100
        return paise % 100 == 0L && Regex("(?<![\\d,.])${rupees}(?![\\d,])").containsMatchIn(source.replace(",", ""))
    }

    /** Names: each word of the value must appear in the source (so "QuickBite Support" passes, "Amazon" doesn't). */
    /**
     * A title may paraphrase ("Submit DBMS record"), but any name, place or number in it must be in
     * the text. Catches a small model copying an example from its instructions.
     */
    fun titleGrounded(title: String, source: String, extra: String? = null): Boolean {
        val hay = norm(source + " " + (extra ?: ""))
        val words = title.split(Regex("[^\\p{L}\\p{M}\\p{N}₹]+")).filter { it.isNotEmpty() }
        val risky = words.drop(1).filter { w -> w.length >= 3 && (w[0].isUpperCase() || w.any(Char::isDigit)) && w.lowercase() !in COMMON } +
            words.take(1).filter { w -> w.any(Char::isDigit) }
        return risky.all { w -> hay.contains(norm(w.removePrefix("₹"))) }
    }

    private val COMMON = setOf("vote", "submit", "pay", "return", "refund", "bill", "call", "meet", "doctor", "appointment", "movie", "show",
        "trip", "train", "flight", "bus", "exam", "class", "lab", "record", "due", "today", "tomorrow", "tonight", "morning", "evening",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "mon", "tue", "wed", "thu", "fri", "sat", "sun",
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec", "cancel", "renewal", "trial", "wi-fi", "wifi", "upi", "pnr")

    fun nameGrounded(value: String, source: String, extra: String? = null): Boolean {
        if (!looksLikeName(value)) return false
        val words = value.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length > 1 }
        if (words.isEmpty()) return false
        val hay = (source + " " + (extra ?: "")).lowercase()
        return words.all { hay.contains(it) }
    }

    private val MONTHS = Regex("(?i)^(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*$")

    /**
     * A person or shop, not a date, amount or ID the model put in the "who" slot ("Dec-2026.",
     * "Rs 500", "OD4312987765"): mostly letters, and not a month name.
     */
    fun looksLikeName(value: String): Boolean {
        val v = value.trim()
        val letters = v.count { it.isLetter() }
        val digits = v.count { it.isDigit() }
        if (letters < 2 || digits > letters / 2) return false
        val words = v.split(Regex("[^\\p{L}\\p{M}]+")).filter { it.isNotBlank() }
        return words.isNotEmpty() && !words.all { MONTHS.matches(it) }
    }

    /** Keeps only the values that ground, so callers can show what was dropped. */
    fun <T> keep(values: List<T>, source: String, asText: (T) -> String): Pair<List<T>, List<T>> =
        values.partition { isGrounded(asText(it), source) }

    private fun norm(s: String): String = buildString {
        for (c in s.lowercase()) if (c.isLetterOrDigit()) append(c)
    }.removePrefix("rs").removePrefix("inr")
}
