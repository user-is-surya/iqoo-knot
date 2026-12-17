package com.codefathers.knot.knots

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

enum class Status { Open, Done, Dismissed }

/** One saved thing: a promise, a reference, a place. Times are epoch millis. */
@Entity(tableName = "knots", indices = [Index("status", "direction", "dueAt")])
data class Knot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: CardType,
    val direction: Direction,
    val title: String,
    val counterparty: String? = null,
    val amountPaise: Long? = null,
    /** Reference IDs as "Kind:value" lines, e.g. "OrderId:QB-58213". */
    val refs: String = "",
    val dueAt: Long? = null,
    val dueHasTime: Boolean = false,
    /** How the due date was worked out, shown on the card. */
    val dueExplanation: String? = null,
    val duePhrase: String? = null,
    /** The time the text was written (or captured), which relative dates count from. */
    val baseAt: Long,
    val baseFromMessage: Boolean,
    val sourceText: String,
    val sourcePackage: String? = null,
    val sourceLabel: String? = null,
    val place: String? = null,
    /** Who wrote the message: "me", a name, or null. */
    val speaker: String? = null,
    val chatTitle: String? = null,
    val status: Status = Status.Open,
    val createdAt: Long,
    val updatedAt: Long,
    val doneAt: Long? = null,
    val snoozedUntil: Long? = null,
    /** Why it was untied, e.g. "₹1,249 credited, UPI ref 412345678901". */
    val untieNote: String? = null,
    val sensitive: Boolean = false,
    /** "rules" or the model that filled the card, for the Lab screen. */
    val filledBy: String = "rules",
    /** A private copy of the picture it came from (a ticket, a bill), in app storage. */
    val attachment: String? = null,
    /** Where the picture came from (a screenshot's content URI), so the sweeper can offer to clear it. */
    val origin: String? = null,
) {
    val refList: List<Pair<String, String>>
        get() = refs.lines().filter { ':' in it }.map { it.substringBefore(':') to it.substringAfter(':') }
}

/** Full-text index over the searchable parts of a knot, kept in sync by Room. */
@Fts4(contentEntity = Knot::class)
@Entity(tableName = "knots_fts")
data class KnotFts(
    val title: String,
    val counterparty: String?,
    val refs: String,
    val sourceText: String,
)
