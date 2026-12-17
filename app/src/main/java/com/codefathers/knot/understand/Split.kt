package com.codefathers.knot.understand

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.understand.tier0.Entity
import com.codefathers.knot.understand.tier0.Extractors.formatRupees

/**
 * "I paid 1200 for dinner, split 4 ways with Arjun, Priya and Rahul" becomes one IOU per friend
 * (₹300 each). Only for money the user paid: their own message, or a selection with no sender.
 */
object Split {
    private val CUE = Regex("(?i)\\b(split|divide[d]?|share[d]?)\\b.{0,40}?\\b(?:(\\d{1,2}|two|three|four|five|six|seven|eight|nine|ten) (?:ways|people|of us|members|persons)|equally|between|among|with)\\b|\\b(?:per head|each (?:pay|owes?|gives?))\\b")
    private val COUNT = Regex("(?i)\\b(\\d{1,2}|two|three|four|five|six|seven|eight|nine|ten) (?:ways|people|of us|members|persons)\\b")
    private val NAMES = Regex("(?i)\\b(?:with|between|among|and)\\s+((?:[A-Z][\\p{L}]+(?:\\s*,\\s*|\\s+and\\s+|\\s*&\\s*)?){1,9})")
    private val FOR = Regex("(?i)\\bfor (?:the |our )?([\\p{L} ]{3,24}?)(?=[,.!]|\\s+(?:split|divide|share|with|between|among|each|per|today|yesterday|last)\\b|$)")
    /** "paid 1200", "bill was 2,400": splits rarely bother with a ₹ sign. */
    private val BARE = Regex("(?i)\\b(?:paid|spent|bill(?: was| is| came to)?|total(?: was| is)?|cost)\\s*(?:rs\\.?|₹|inr)?\\s*(\\d[\\d,]{1,8})\\b")
    private val WORDS = mapOf("two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10)
    private val NOT_NAMES = setOf("me", "us", "you", "everyone", "all", "friends", "the", "my", "our", "them", "him", "her", "i")

    fun looksLikeSplit(text: String) = CUE.containsMatchIn(text)

    /** IOU drafts, one per friend, or null if this isn't a split the user paid for. */
    fun expand(d: Draft): List<Draft>? {
        val text = d.fullText ?: d.text
        if (!looksLikeSplit(text) || d.fromMe == false) return null
        val total = d.entities.filter { it.kind == Entity.Kind.Money && it.paise != null }.maxOfOrNull { it.paise!! }
            ?: BARE.find(text)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()?.times(100)
            ?: return null

        val names = NAMES.findAll(text).flatMap { m ->
            m.groupValues[1].split(Regex("\\s*,\\s*|\\s+and\\s+|\\s*&\\s*")).map { it.trim() }
        }.filter { it.length >= 2 && it[0].isUpperCase() && it.lowercase() !in NOT_NAMES }.distinct().toList()

        val people = COUNT.find(text)?.groupValues?.get(1)?.let { it.toIntOrNull() ?: WORDS[it.lowercase()] }
            ?: if (names.isNotEmpty()) names.size + 1 else return null
        if (people !in 2..12) return null
        val share = total / people
        val friends = (names + (names.size + 1 until people).map { "Friend $it" }).take(people - 1)
        val what = FOR.find(text)?.groupValues?.get(1)?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

        return friends.map { name ->
            d.copy(
                type = CardType.Iou,
                direction = Direction.OwedToYou,
                counterparty = name,
                amountPaise = share,
                title = "$name owes ${formatRupees(share)}" + (what?.let { " for $it" } ?: ""),
                mentions = 1,
            )
        }
    }

    /** A friendly nudge to send, in plain words. */
    fun nudge(name: String, sharePaise: Long, what: String?, upiId: String?): String = buildString {
        append("Hey ${name.substringBefore(' ')}, your share")
        what?.let { append(" for $it") }
        append(" is ${formatRupees(sharePaise)}.")
        upiId?.let { append(" UPI: $it") }
        append(" Thanks!")
    }
}
