package com.codefathers.knot.act.appfunctions

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint

/**
 * Level D: Knot's own functions for the phone's assistant (Android 16 and up). The compiler
 * makes the real service, KnotFunctionService, from this class. On older phones the service is
 * switched off in the manifest and nothing here is ever loaded.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "KnotFunctionService",
    appFunctionXmlFileName = "knot_functions",
)
abstract class KnotAppFunctionService : AppFunctionService() {

    /**
     * Ties a knot from a message the user has, like "Your refund of Rs 1,249 will be credited in
     * 5-7 working days" or "I'll send the report by Monday 9 AM". Knot works out the kind of
     * promise, who owes whom, the amount and the due date on the phone, keeps only values that
     * are in the text, and sets a reminder. OTPs, Aadhaar numbers and scam messages are never saved.
     *
     * @param text The message, exactly as written.
     * @param from Who wrote the message: "me" when the user wrote it, the sender's name when
     *   someone else did, or null when not known.
     * @return The knots tied or updated, or why nothing was saved.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun createKnotFromText(text: String, from: String?): TieResult =
        KnotFunctions.createFromText(this, text, from)

    /**
     * Lists the user's open promises and plans that are due soon, plus promises that are late:
     * refunds owed to them, bills they have to pay, money friends owe, tasks, events and trips.
     *
     * @param days How many days ahead to look, from 0 (today only) to 60. Null means 7.
     * @return The knots due, late ones first, and a one-line summary.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listWhatsDue(days: Int?): DueList = KnotFunctions.listDue(days)

    /**
     * Searches the user's knots offline and answers from them, like "rahul wifi password",
     * "when is my refund from QuickBite coming", "how much do people owe me" or "what's due
     * this week". Private knots are never opened here; the user unlocks them in Knot.
     *
     * @param query The question or words to look for, in any language.
     * @return A direct answer when the knots give one, and the matching knots.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchKnots(query: String): SearchAnswer = KnotFunctions.search(query)
}
