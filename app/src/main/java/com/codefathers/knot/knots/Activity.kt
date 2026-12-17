package com.codefathers.knot.knots

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** One line in the activity log: everything Knot did, or helped you do. Kept in the encrypted database. */
@Entity(tableName = "activity", indices = [Index("at")])
data class Activity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    /** tie, edit, untie, auto_untie, reopen, snooze, delete, action, vote, follow_up, reminder, scam_blocked */
    val what: String,
    val knotId: Long? = null,
    val title: String? = null,
    val detail: String? = null,
)

@Dao
interface ActivityDao {
    @Insert suspend fun insert(a: Activity)
    @Query("SELECT * FROM activity ORDER BY at DESC LIMIT :limit") fun observe(limit: Int = 300): Flow<List<Activity>>
    @Query("DELETE FROM activity WHERE at < :before") suspend fun trim(before: Long)
    @Query("DELETE FROM activity") suspend fun clear()
}
