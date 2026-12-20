package com.codefathers.knot.understand

import com.codefathers.knot.knots.Knot
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Search by meaning for Ask Knot: "Rahul's internet code?" finds the card that says "wifi
 * password", and a Tamil question finds a Tanglish card. The numbers come from EmbeddingGemma
 * on the phone ([com.codefathers.knot.understand.llm.Embedder]); this part is plain maths so it
 * can be tested anywhere.
 */
object Meaning {

    /** What a knot is about, in the words a question would use. Changes when the card changes. */
    fun textOf(k: Knot): String {
        val refs = k.refList.filter { it.first != "WifiPassword" }.joinToString(", ") { "${it.first} ${it.second}" }
        val body = listOfNotNull(
            k.type.name.lowercase(),
            k.counterparty,
            k.place,
            refs.takeIf { it.isNotBlank() },
            k.chatTitle,
            k.sourceText.take(600),
        ).joinToString(". ")
        return "title: ${k.title} | text: $body"
    }

    /** EmbeddingGemma's prompt for a search question. */
    fun queryText(q: String) = "task: search result | query: ${q.trim()}"

    /** A cheap fingerprint of [textOf], so an edited card gets a fresh vector. */
    fun stamp(text: String): Int = text.hashCode()

    fun pack(v: FloatArray): ByteArray =
        ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply { v.forEach { putFloat(it) } }.array()

    fun unpack(b: ByteArray): FloatArray {
        val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(b.size / 4) { buf.getFloat() }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return if (na == 0f || nb == 0f) 0f else dot / (sqrt(na) * sqrt(nb))
    }

    /**
     * Closest knots to the question, best first. A card counts only when it clearly stands out from
     * the rest (unrelated questions score every card about the same), so a question with no answer
     * finds nothing rather than the least bad card.
     */
    fun nearest(q: FloatArray, vectors: Map<Long, FloatArray>, limit: Int = 4): List<Pair<Long, Float>> {
        val scored = vectors.map { (id, v) -> id to cosine(q, v) }.sortedByDescending { it.second }
        val best = scored.firstOrNull()?.second ?: return emptyList()
        val median = scored[scored.size / 2].second
        // with only a few cards there is no "rest" to stand out from: then only a clear match counts
        // (an unrelated "gas booking?" scored a lone refund card 0.6 and got the refund as its answer)
        if (scored.size < 4) return scored.filter { it.second >= SURE && it.second >= best - MARGIN }.take(limit)
        val standsOut = best - median >= SPREAD
        if (best < FLOOR || (!standsOut && best < SURE)) return emptyList()
        return scored.filter { it.second >= FLOOR && it.second >= best - MARGIN }.take(limit)
    }

    /**
     * One list from both searches: knots both found first, then meaning, then words. Word search
     * stays because it is exact for IDs and names; meaning covers other words and languages.
     */
    fun merge(byMeaning: List<Long>, byWords: List<Long>): List<Long> {
        val both = byMeaning.filter { it in byWords }
        return (both + byMeaning + byWords).distinct()
    }

    // Measured on the M35 (EmbeddingGemma 2 text, 256 numbers, 6 cards): a paraphrased question
    // scored its card 0.77-0.80 and the others 0.56-0.69; an unrelated one scored all of them 0.60-0.64
    // (best 0.04 above the middle); Hinglish "paisa kab wapas aayega" put the refund 0.07 above the middle.
    // Few samples, so this leans towards finding: Gemma still says "not found" when the cards don't answer.
    const val FLOOR = 0.55f
    const val SURE = 0.75f
    const val SPREAD = 0.06f
    const val MARGIN = 0.08f
}
