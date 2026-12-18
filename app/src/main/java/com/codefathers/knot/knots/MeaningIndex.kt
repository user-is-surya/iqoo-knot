package com.codefathers.knot.knots

import android.content.Context
import android.util.Log
import com.codefathers.knot.understand.Meaning
import com.codefathers.knot.understand.llm.Embedder
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps a meaning vector for every askable knot, made on the phone and stored in the encrypted
 * database. Only runs when Ask Knot is open (no background work): new or edited cards get their
 * vector then, a few at a time, ~30 ms each.
 */
object MeaningIndex {
    private const val TAG = "Knot.Embed"
    private val lock = Mutex()

    /** Bring vectors up to date and return them by knot id; empty when the model isn't on this phone. */
    suspend fun refresh(context: Context, repo: KnotRepository, knots: List<Knot>): Map<Long, FloatArray> = lock.withLock {
        if (!Embedder.available(context)) return@withLock emptyMap()
        val model = Embedder.modelLabel()
        val have = repo.vectors.all(model).associateBy { it.knotId }
        val texts = knots.associate { it.id to Meaning.textOf(it) }
        val stale = knots.filter { k -> have[k.id]?.stamp != Meaning.stamp(texts.getValue(k.id)) }
        val fresh = if (stale.isEmpty()) emptyList() else {
            val vs = Embedder.embed(context, stale.map { texts.getValue(it.id) }) ?: return@withLock have.mapValues { Meaning.unpack(it.value.vector) }
            stale.zip(vs).map { (k, v) -> KnotVector(k.id, model, Meaning.stamp(texts.getValue(k.id)), Meaning.pack(v)) }
                .also { repo.vectors.put(it); repo.vectors.dropOrphans() }
        }
        if (fresh.isNotEmpty()) Log.i(TAG, "indexed ${fresh.size} of ${knots.size}")
        val ids = knots.map { it.id }.toSet()
        (have.values.filter { it.knotId in ids && it.knotId !in fresh.map { f -> f.knotId } } + fresh)
            .associate { it.knotId to Meaning.unpack(it.vector) }
    }

    /** Knot ids closest in meaning to [question], best first, with their scores. */
    suspend fun find(context: Context, repo: KnotRepository, knots: List<Knot>, question: String): List<Pair<Long, Float>> {
        val vectors = refresh(context, repo, knots)
        if (vectors.isEmpty()) return emptyList()
        val q = Embedder.embed(context, listOf(Meaning.queryText(question)))?.firstOrNull() ?: return emptyList()
        val all = vectors.map { (id, v) -> id to Meaning.cosine(q, v) }.sortedByDescending { it.second }
        // the top scores go to the log (ids and numbers only, never the text) so the cut-off can be checked
        Log.i(TAG, "scores " + all.take(4).joinToString { "${it.first}:${"%.2f".format(it.second)}" })
        return Meaning.nearest(q, vectors)
    }
}
