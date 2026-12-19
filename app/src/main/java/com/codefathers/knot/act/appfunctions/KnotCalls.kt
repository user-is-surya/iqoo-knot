package com.codefathers.knot.act.appfunctions

import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import com.codefathers.knot.understand.Ask
import com.codefathers.knot.understand.Draft
import com.codefathers.knot.understand.Scam
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Extractors
import com.codefathers.knot.understand.tier0.fmtDay
import com.codefathers.knot.understand.tier0.fmtTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The rules behind Knot's App Functions, kept apart from Android so they are tested on the PC:
 * what is refused, which knots count as due, and what an assistant may see of a knot.
 */
object KnotCalls {
    /** Longer than any message worth a knot; a whole document should come through Share instead. */
    const val MAX_CHARS = 4000
    const val MAX_TIE = 3
    const val PRIVATE_TITLE = "A private knot"

    /** Why this text is not read at all, or null to go ahead. Scam text gets its reasons back. */
    sealed interface Gate {
        data object Go : Gate
        data class Refuse(val why: String) : Gate
        data class ScamText(val reasons: List<String>) : Gate
    }

    fun gate(text: String): Gate {
        val t = text.trim()
        if (t.isEmpty()) return Gate.Refuse("There is no text to read.")
        if (t.length > MAX_CHARS) return Gate.Refuse("The text is too long (over $MAX_CHARS characters). Share it to Knot instead.")
        val scam = Scam.check(t)
        if (scam.isScam) return Gate.ScamText(scam.reasons)
        // the same lines the sheet shows: OTPs and Aadhaar numbers are never saved
        val kinds = Extractors.extract(t).map { it.kind }.toSet()
        if (Entity.Kind.Otp in kinds) return Gate.Refuse("This looks like an OTP. Knot never saves OTPs.")
        if (Entity.Kind.Aadhaar in kinds) return Gate.Refuse("This has an Aadhaar number. Knot never saves those.")
        return Gate.Go
    }

    /** The drafts worth saving, in the order the user would see them, at most [MAX_TIE]. */
    fun toSave(drafts: List<Draft>): List<Draft> = drafts.filter { it.blockedReason == null && !it.alreadyTied }.take(MAX_TIE)

    /** Why the drafts gave nothing to save, or null when there is something. */
    fun nothingToSave(drafts: List<Draft>): String? = when {
        drafts.isEmpty() || drafts.all { it.blockedReason != null } -> "Knot found nothing to remember in this text."
        drafts.all { it.alreadyTied } -> "This is already in your ledger."
        else -> null
    }

    /**
     * Open knots due from today up to [days] days ahead, plus open promises that are late.
     * Snoozed knots stay hidden until the snooze ends, like in the ledger.
     */
    fun dueSoon(open: List<Knot>, now: Long, days: Int, zone: ZoneId = ZoneId.systemDefault()): List<Knot> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val end = today.plusDays(days.coerceIn(0, 60).toLong() + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        return open.asSequence()
            .filter { it.status == Status.Open && it.dueAt != null }
            .filter { it.snoozedUntil == null || it.snoozedUntil <= now }
            .filter { k -> (k.dueAt!! in start until end) || isLate(k, now, zone) }
            .sortedWith(compareByDescending<Knot> { isLate(it, now, zone) }.thenBy { it.dueAt })
            .toList()
    }

    /** A promise whose time has passed. Events and other knots without a direction are just past, not late. */
    fun isLate(k: Knot, now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        k.status == Status.Open && k.direction != Direction.None && k.dueAt != null &&
            if (k.dueHasTime) k.dueAt < now else Instant.ofEpochMilli(k.dueAt).atZone(zone).toLocalDate()
                .isBefore(Instant.ofEpochMilli(now).atZone(zone).toLocalDate())

    fun dueSummary(list: List<Knot>, now: Long, days: Int, zone: ZoneId = ZoneId.systemDefault()): String {
        val late = list.count { isLate(it, now, zone) }
        val upcoming = list.size - late
        val until = fmtDay(Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(days.coerceIn(0, 60).toLong()))
        val head = when (upcoming) {
            0 -> "Nothing due by $until"
            1 -> "1 thing due by $until"
            else -> "$upcoming things due by $until"
        }
        return head + if (late > 0) ", $late late." else "."
    }

    /** What an assistant sees of a knot. A private knot keeps its title, amount, people and working inside Knot. */
    fun info(k: Knot, now: Long, zone: ZoneId = ZoneId.systemDefault()): KnotInfo {
        val at = k.dueAt?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
        val hidden = k.sensitive
        return KnotInfo(
            id = k.id,
            title = if (hidden) PRIVATE_TITLE else k.title,
            kind = k.type.label,
            direction = when (k.direction) { Direction.OwedToYou -> "owed_to_you"; Direction.YouOwe -> "you_owe"; else -> "none" },
            amount = if (hidden) null else k.amountPaise?.let(Extractors::formatRupees),
            dueAt = at?.toString(),
            due = at?.let { fmtDay(it.toLocalDate()) + if (k.dueHasTime) ", " + fmtTime(it.toLocalTime()) else "" },
            dueWorking = if (hidden) null else k.dueExplanation,
            late = isLate(k, now, zone),
            counterparty = if (hidden) null else k.counterparty,
            isPrivate = hidden,
            done = k.status == Status.Done,
        )
    }

    /** The same knots with private ones' titles hidden, for answers that list titles. */
    fun masked(list: List<Knot>): List<Knot> = list.map { if (it.sensitive) it.copy(title = PRIVATE_TITLE) else it }

    /**
     * Answers a search like Ask Knot does, offline: sums and dues exactly from the ledger, otherwise
     * the best matching knots and, when the top one isn't private, the answer read straight off it.
     */
    fun answer(query: String, open: List<Knot>, hits: List<Knot>, today: LocalDate): Pair<String?, List<Knot>> {
        Ask.exact(query, masked(open), today)?.let { a -> return a.text to a.sources.map { s -> open.first { it.id == s.id } } }
        val ranked = Ask.rank(query, hits).ifEmpty { hits }
        val top = ranked.firstOrNull() ?: return null to emptyList()
        if (top.sensitive) return "That's in a private knot. Open Knot and unlock it to see it." to ranked
        return Ask.direct(query, top)?.text to ranked
    }
}
