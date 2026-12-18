package com.codefathers.knot.knots

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** A knot's meaning as numbers (EmbeddingGemma), kept in the same encrypted database as the knot. */
@Entity(tableName = "knot_vectors")
data class KnotVector(
    @PrimaryKey val knotId: Long,
    /** Which model made it: vectors from different models can't be compared. */
    val model: String,
    /** Fingerprint of the text it was made from, so an edited card is redone. */
    val stamp: Int,
    val vector: ByteArray,
)

@Dao
interface VectorDao {
    @Query("SELECT * FROM knot_vectors WHERE model = :model")
    suspend fun all(model: String): List<KnotVector>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(list: List<KnotVector>)

    /** Vectors whose knot is gone. */
    @Query("DELETE FROM knot_vectors WHERE knotId NOT IN (SELECT id FROM knots)")
    suspend fun dropOrphans()
}
