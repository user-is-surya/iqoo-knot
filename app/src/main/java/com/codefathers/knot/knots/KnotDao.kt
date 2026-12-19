package com.codefathers.knot.knots

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface KnotDao {

    @Insert
    suspend fun insert(knot: Knot): Long

    @Update
    suspend fun update(knot: Knot)

    @Query("SELECT * FROM knots WHERE id = :id")
    suspend fun get(id: Long): Knot?

    @Query("SELECT * FROM knots WHERE id = :id")
    fun observe(id: Long): Flow<Knot?>

    /** The ledger: open promises one way, soonest first, undated last. */
    @Query(
        """SELECT * FROM knots WHERE status = 'Open' AND direction = :direction
           ORDER BY dueAt IS NULL, dueAt, createdAt DESC""",
    )
    fun observeOpen(direction: Direction): Flow<List<Knot>>

    /** Everything that isn't a promise (Wi-Fi, references, places...), newest first. */
    /** Trials and auto-renewals, open or cancelled, for the subscriptions strip. */
    @Query("SELECT * FROM knots WHERE type = 'Renewal' AND status != 'Dismissed' ORDER BY dueAt")
    fun observeRenewals(): Flow<List<Knot>>

    @Query("SELECT * FROM knots WHERE status = 'Open' AND direction = 'None' ORDER BY createdAt DESC")
    fun observeSaved(): Flow<List<Knot>>

    @Query("SELECT * FROM knots WHERE status = 'Done' ORDER BY doneAt DESC LIMIT :limit")
    fun observeUntied(limit: Int = 50): Flow<List<Knot>>

    /** The latest open knots, so Gemma can see what a new message might change. */
    @Query("SELECT * FROM knots WHERE status = 'Open' ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun recentOpen(limit: Int = 12): List<Knot>

    /** Open money promises owed to the user: candidates when a credit SMS arrives. */
    @Query("SELECT * FROM knots WHERE status = 'Open' AND direction = 'OwedToYou' AND amountPaise IS NOT NULL")
    suspend fun openOwedWithAmount(): List<Knot>

    /** Open promises with a due date, to (re)schedule reminders. */
    @Query("SELECT * FROM knots WHERE counterparty = :who COLLATE NOCASE AND dueAt IS NOT NULL AND status != 'Dismissed'")
    suspend fun withCounterparty(who: String): List<Knot>

    /** Knots tied from a picture in the gallery whose day is over: their screenshots can go. */
    @Query("SELECT * FROM knots WHERE origin LIKE 'content://media/%' AND (status = 'Done' OR (dueAt IS NOT NULL AND dueAt < :before))")
    suspend fun pastPictures(before: Long): List<Knot>

    @Query("UPDATE knots SET origin = NULL WHERE id IN (:ids)")
    suspend fun forgetOrigins(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM knots WHERE origin = :uri")
    suspend fun countOrigin(uri: String): Int

    /** Everything Ask Knot can answer from: open and untied knots, newest first. */
    @Query("SELECT * FROM knots WHERE status != 'Dismissed' ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun askable(limit: Int = 500): List<Knot>

    @Query("SELECT * FROM knots WHERE status = 'Open' AND dueAt IS NOT NULL")
    suspend fun openWithDue(): List<Knot>

    @Query(
        """SELECT knots.* FROM knots JOIN knots_fts ON knots.id = knots_fts.rowid
           WHERE knots_fts MATCH :query ORDER BY knots.createdAt DESC LIMIT :limit""",
    )
    suspend fun search(query: String, limit: Int = 20): List<Knot>

    @Query("UPDATE knots SET status = 'Done', doneAt = :at, updatedAt = :at, untieNote = :note WHERE id = :id")
    suspend fun markDone(id: Long, at: Long, note: String?)

    @Query("UPDATE knots SET status = 'Open', doneAt = NULL, untieNote = NULL, updatedAt = :at WHERE id = :id")
    suspend fun reopen(id: Long, at: Long)

    @Query("UPDATE knots SET snoozedUntil = :until, updatedAt = :at WHERE id = :id")
    suspend fun snooze(id: Long, until: Long?, at: Long)

    @Query("DELETE FROM knots WHERE id = :id")
    suspend fun delete(id: Long)
}
