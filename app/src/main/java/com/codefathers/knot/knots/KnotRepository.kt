package com.codefathers.knot.knots

import android.util.Log
import com.codefathers.knot.KnotApp
import com.codefathers.knot.promise.Reminders
import kotlinx.coroutines.flow.Flow

/** The one place the app reads and writes knots. */
class KnotRepository(private val dao: KnotDao, private val log: ActivityDao, val vectors: VectorDao) {

    fun activity(): Flow<List<Activity>> = log.observe()
    suspend fun clearActivity() = log.clear()

    /** Writes one activity line. Never message text: what happened, to which knot, and a short detail. */
    suspend fun log(what: String, knotId: Long? = null, title: String? = null, detail: String? = null) {
        runCatching {
            log.insert(Activity(at = System.currentTimeMillis(), what = what, knotId = knotId, title = title, detail = detail))
            log.trim(System.currentTimeMillis() - 90L * 24 * 3600 * 1000)
        }
    }


    fun ledger(direction: Direction): Flow<List<Knot>> = dao.observeOpen(direction)
    fun saved(): Flow<List<Knot>> = dao.observeSaved()
    fun renewals(): Flow<List<Knot>> = dao.observeRenewals()
    fun untied(): Flow<List<Knot>> = dao.observeUntied()
    fun observe(id: Long): Flow<Knot?> = dao.observe(id)

    suspend fun get(id: Long) = dao.get(id)

    suspend fun tie(knot: Knot): Long {
        val now = System.currentTimeMillis()
        val clean = KnotSource.withCleanSource(knot, KnotApp.instance.packageName)
        val id = dao.insert(PrivateKnots.mark(clean).copy(createdAt = now, updatedAt = now))
        dao.get(id)?.let { Reminders.schedule(KnotApp.instance, it) }
        Log.i(TAG, "tie id=$id type=${knot.type} dir=${knot.direction} due=${knot.dueAt != null} by=${knot.filledBy}")
        log("tie", id, clean.title, KnotSource.logDetail(clean))
        return id
    }

    suspend fun update(knot: Knot) {
        val k = knot.copy(updatedAt = System.currentTimeMillis(), snoozedUntil = null)
        dao.update(k)
        Reminders.schedule(KnotApp.instance, k)
        log("edit", k.id, k.title)
    }

    suspend fun untie(id: Long, note: String?) {
        dao.markDone(id, System.currentTimeMillis(), note)
        Reminders.cancel(KnotApp.instance, id)
        com.codefathers.knot.promise.Countdown.stop(KnotApp.instance, id)
        Log.i(TAG, "untie id=$id auto=${note != null}")
        log(if (note != null) "auto_untie" else "untie", id, dao.get(id)?.title, note?.take(80))
    }

    suspend fun recentOpen(limit: Int = 12) = dao.recentOpen(limit)

    /**
     * A new message about an open knot: if it says the promise was kept, untie it; otherwise
     * move the knot to the new details (new time, new place), keeping its history in the source.
     */
    suspend fun applyUpdate(id: Long, from: Knot): Boolean {
        val old = dao.get(id) ?: return false
        val now = System.currentTimeMillis()
        if (KEPT.containsMatchIn(from.sourceText) && !FUTURE.containsMatchIn(from.sourceText) && old.direction != Direction.None) {
            dao.markDone(id, now, "Settled by a later message: \"${from.sourceText.take(120)}\"")
            Reminders.cancel(KnotApp.instance, id)
            Log.i(TAG, "update id=$id settled")
            log("auto_untie", id, old.title, "a later message said it's done")
            return true
        }
        dao.update(
            old.copy(
                title = from.title,
                dueAt = from.dueAt ?: old.dueAt,
                dueHasTime = if (from.dueAt != null) from.dueHasTime else old.dueHasTime,
                dueExplanation = from.dueExplanation ?: old.dueExplanation,
                duePhrase = from.duePhrase ?: old.duePhrase,
                place = from.place ?: old.place,
                sourceText = from.sourceText + "\n\nEarlier: " + old.sourceText,
                updatedAt = now,
            ),
        )
        dao.get(id)?.let { Reminders.schedule(KnotApp.instance, it) }
        Log.i(TAG, "update id=$id changed")
        log("edit", id, from.title, "updated by a later message")
        return false
    }

    suspend fun reopen(id: Long) {
        dao.reopen(id, System.currentTimeMillis())
        log("reopen", id, dao.get(id)?.title)
        dao.get(id)?.let { Reminders.schedule(KnotApp.instance, it) }
    }
    suspend fun snooze(id: Long, until: Long?) {
        dao.snooze(id, until, System.currentTimeMillis())
        log("snooze", id, dao.get(id)?.title)
    }
    suspend fun delete(id: Long) {
        Reminders.cancel(KnotApp.instance, id)
        com.codefathers.knot.promise.Countdown.stop(KnotApp.instance, id)
        log("delete", id, dao.get(id)?.title)
        dao.delete(id)
    }

    suspend fun openOwedWithAmount() = dao.openOwedWithAmount()
    suspend fun openWithDue() = dao.openWithDue()

    /** Private on or off; keeps everything else (a snooze too) as it is. */
    suspend fun setPrivate(id: Long, private: Boolean) {
        val k = dao.get(id) ?: return
        dao.update(k.copy(sensitive = private, updatedAt = System.currentTimeMillis()))
        log(if (private) "made_private" else "made_open", id, if (private) null else k.title)
    }

    suspend fun askable(limit: Int = 500) = dao.askable(limit)

    /** Full-text search; each word is matched as a prefix ("wifi" finds "wifi", "rahul" finds "rahul's"). */
    suspend fun search(text: String): List<Knot> {
        val words = text.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length > 1 }
        if (words.isEmpty()) return emptyList()
        return dao.search(words.joinToString(" OR ") { "$it*" })
    }

    private companion object {
        const val TAG = "Knot.Store"
        val KEPT = Regex(
            "(?i)\\b(credited|received|got it|delivered|refunded|paid|returned|sent it|done|completed|submitted|cleared|settled)\\b|" +
                "kedaichiduchu|vandhuduchu|anupiten|mil gaya|aa gaya|de diya|ho gaya",
        )
        val FUTURE = Regex("(?i)\\b(will|shall|going to|within|expected|by tomorrow)\\b|\\bin \\d")
    }

    /** Screenshots that have done their job: the ticket's day is over, or the knot is untied. */
    suspend fun pastPictures(now: Long = System.currentTimeMillis()) = dao.pastPictures(now - 24 * 3_600_000L)
    suspend fun forgetOrigins(ids: List<Long>) = dao.forgetOrigins(ids)
    suspend fun alreadyTied(uri: String) = dao.countOrigin(uri) > 0

    /** How well someone has kept their promises to the user, from knots with a due date. */
    suspend fun record(who: String, now: Long = System.currentTimeMillis()): PromiseRecord? =
        PromiseRecord.of(who, dao.withCounterparty(who.trim()), now)
}

/** "Flipkart: on time 4 of 5". Counts only knots that have run their course (untied, or late). */
data class PromiseRecord(val who: String, val onTime: Int, val late: Int, val stillLate: Int) {
    val total get() = onTime + late + stillLate
    val line: String get() = when {
        total == 0 -> ""
        late + stillLate == 0 -> "$who kept $onTime of $total on time"
        else -> "$who: on time $onTime of $total" + if (stillLate > 0) ", $stillLate still late" else ""
    }

    companion object {
        /** A day's grace for date-only promises: "by Sunday" kept on Sunday night is on time. */
        fun of(who: String, knots: List<Knot>, now: Long): PromiseRecord? {
            var onTime = 0; var late = 0; var stillLate = 0
            for (k in knots) {
                val due = k.dueAt ?: continue
                val grace = if (k.dueHasTime) 15 * 60_000L else 0L
                when {
                    k.status == Status.Done && k.doneAt != null -> if (k.doneAt <= due + grace) onTime++ else late++
                    k.status == Status.Open && due + grace < now -> stillLate++
                }
            }
            return PromiseRecord(who, onTime, late, stillLate).takeIf { it.total > 0 }
        }
    }
}

/** Cleans up where a knot came from before it is saved or shown. */
object KnotSource {
    /** Apps that are not a real source: Knot itself (text picked inside Knot) and the adb shell. */
    private val NOT_A_SOURCE = setOf("com.android.shell", "android", "com.android.systemui")

    /**
     * Drops a source that means nothing to the user ("Knot", "Shell"), so cards, Ask and Activity
     * never say "from Knot". The other party (Flipkart) is what people want to see instead.
     */
    fun withCleanSource(k: Knot, ownPackage: String): Knot {
        val pkg = k.sourcePackage
        val selfOrShell = pkg != null && (pkg == ownPackage || pkg.startsWith("$ownPackage.") || pkg in NOT_A_SOURCE)
        val label = k.sourceLabel?.trim()
        val junkLabel = label != null && label.lowercase() in setOf("knot", "shell", "android", "android system", "unknown", "")
        return if (selfOrShell || junkLabel) k.copy(sourcePackage = if (selfOrShell) null else pkg, sourceLabel = null) else k
    }

    /** "Refund, from Flipkart": the other party first, else the app it came from, else just the kind. */
    fun logDetail(k: Knot): String {
        val from = k.counterparty?.trim()?.takeIf { it.isNotEmpty() && !it.equals("me", true) } ?: k.sourceLabel?.trim()?.takeIf { it.isNotEmpty() }
        return listOfNotNull(k.type.label, from?.let { "from $it" }).joinToString(", ")
    }
}
