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
    fun nameGrounded(value: String, source: String, extra: String? = null): Boolean {
        val words = value.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length > 1 }
        if (words.isEmpty()) return false
        val hay = (source + " " + (extra ?: "")).lowercase()
        return words.all { hay.contains(it) }
    }

    /** Keeps only the values that ground, so callers can show what was dropped. */
    fun <T> keep(values: List<T>, source: String, asText: (T) -> String): Pair<List<T>, List<T>> =
        values.partition { isGrounded(asText(it), source) }

    private fun norm(s: String): String = buildString {
        for (c in s.lowercase()) if (c.isLetterOrDigit()) append(c)
    }.removePrefix("rs").removePrefix("inr")
}
