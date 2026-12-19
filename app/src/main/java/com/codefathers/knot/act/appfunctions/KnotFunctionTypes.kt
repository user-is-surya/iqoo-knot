package com.codefathers.knot.act.appfunctions

import androidx.appfunctions.AppFunctionSerializable

/**
 * One knot as an assistant sees it. Never the message text itself; private knots (Wi-Fi
 * passwords, IDs) show only that they exist.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class KnotInfo(
    /** Knot's id for this knot. */
    val id: Long,
    /** Short title, like "Refund for order 4471" or "Arjun pays you back ₹300". */
    val title: String,
    /** The kind of knot: Refund, Delivery or pickup, Callback, Money owed, Task, Bill, Event, Renewal, Travel, Place, Wi-Fi, Reference number, Contact, Warranty, List, Document or Note. */
    val kind: String,
    /** Which way the promise points: "owed_to_you", "you_owe" or "none". */
    val direction: String,
    /** The amount in rupees as text, like "₹1,249", or null. */
    val amount: String?,
    /** When it is due, as a local ISO-8601 date-time like "2026-12-29T00:00", or null when it has no date. */
    val dueAt: String?,
    /** The due day in words, like "Tue 29 Dec" or "Tue 29 Dec, 6:00 PM", or null. */
    val due: String?,
    /** How Knot worked out the due date, like "5-7 working days from Sat 19 Dec, later end, Sundays skipped". */
    val dueWorking: String?,
    /** True when the due time has passed and the promise is still open. */
    val late: Boolean,
    /** The other person or company, or null. */
    val counterparty: String?,
    /** True for a private knot; its details stay inside Knot behind the fingerprint. */
    val isPrivate: Boolean,
    /** True when the knot is untied (the promise was kept). */
    val done: Boolean,
)

/** What happened when Knot read a piece of text. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class TieResult(
    /** New knots tied from the text. */
    val tied: List<KnotInfo>,
    /** Knots already in the ledger that the text changed (a new time, a new place) or settled. */
    val updated: List<KnotInfo>,
    /** How many things in the text were already in the ledger with nothing new. */
    val alreadyThere: Int,
    /** Why nothing was saved, when nothing was: empty text, an OTP, a scam, or nothing worth keeping. Null when something was saved. */
    val notSaved: String?,
    /** Scam warning reasons, when the text looks like a scam. Scam text is never saved. */
    val scamReasons: List<String>,
    /** Who read the text: "rules" or the on-phone Gemma model's name. */
    val readBy: String,
)

/** Knots that are due soon or late. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class DueList(
    /** One sentence to read out, like "3 things due by Sat 26 Dec, 1 late." */
    val summary: String,
    /** The knots, late ones first, then by due time. */
    val knots: List<KnotInfo>,
    /** How many of them are late. */
    val lateCount: Int,
)

/** The answer to a search over the user's knots. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class SearchAnswer(
    /** A direct answer worked out from the knots, like "Wi-Fi Rahul_Home, password ...", or null when there is none. */
    val answer: String?,
    /** The matching knots, best first. */
    val knots: List<KnotInfo>,
)
