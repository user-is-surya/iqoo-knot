package com.codefathers.knot.knots

import android.util.Log
import kotlinx.coroutines.flow.Flow

/** The one place the app reads and writes knots. */
class KnotRepository(private val dao: KnotDao) {

    fun ledger(direction: Direction): Flow<List<Knot>> = dao.observeOpen(direction)
    fun saved(): Flow<List<Knot>> = dao.observeSaved()
    fun untied(): Flow<List<Knot>> = dao.observeUntied()
    fun observe(id: Long): Flow<Knot?> = dao.observe(id)

    suspend fun get(id: Long) = dao.get(id)

    suspend fun tie(knot: Knot): Long {
        val now = System.currentTimeMillis()
        val id = dao.insert(knot.copy(createdAt = now, updatedAt = now))
        Log.i(TAG, "tie id=$id type=${knot.type} dir=${knot.direction} due=${knot.dueAt != null} by=${knot.filledBy}")
        return id
    }

    suspend fun update(knot: Knot) = dao.update(knot.copy(updatedAt = System.currentTimeMillis()))

    suspend fun untie(id: Long, note: String?) {
        dao.markDone(id, System.currentTimeMillis(), note)
        Log.i(TAG, "untie id=$id auto=${note != null}")
    }

    suspend fun reopen(id: Long) = dao.reopen(id, System.currentTimeMillis())
    suspend fun snooze(id: Long, until: Long?) = dao.snooze(id, until, System.currentTimeMillis())
    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun openOwedWithAmount() = dao.openOwedWithAmount()
    suspend fun openWithDue() = dao.openWithDue()

    /** Full-text search; each word is matched as a prefix ("wifi" finds "wifi", "rahul" finds "rahul's"). */
    suspend fun search(text: String): List<Knot> {
        val words = text.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length > 1 }
        if (words.isEmpty()) return emptyList()
        return dao.search(words.joinToString(" OR ") { "$it*" })
    }

    private companion object { const val TAG = "Knot.Store" }
}
