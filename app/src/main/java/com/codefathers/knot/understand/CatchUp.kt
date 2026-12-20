package com.codefathers.knot.understand

/** One line of a group catch-up, with the message it came from. */
data class CatchUpLine(val say: String, val line: Int, val mention: Boolean = false)

/**
 * Group catch-up: what the group decided or changed (from Gemma, checked), and the messages that
 * mention the user by name (found by us, no model needed).
 */
object CatchUp {
    /** Busy enough to be worth a catch-up. */
    fun wanted(t: Transcript) = t.isChat && t.lines.count { it.fromMe != true } >= 8

    fun mentions(t: Transcript, myName: String?): List<CatchUpLine> {
        val names = myName?.split(Regex("[,\\s]+"))?.map { it.trim() }?.filter { it.length >= 3 } ?: return emptyList()
        if (names.isEmpty()) return emptyList()
        val rx = Regex("(?i)(?<![\\p{L}])@?(" + names.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}])")
        return t.lines.mapIndexedNotNull { i, l ->
            if (l.fromMe == true || !rx.containsMatchIn(l.text)) return@mapIndexedNotNull null
            val who = l.speaker ?: "Someone"
            CatchUpLine("$who: ${l.text.trim().take(90)}", i, mention = true)
        }.takeLast(3)
    }

    /** Gemma's lines, kept only if they point at a real message and every number in them is in it. */
    fun checked(t: Transcript, digest: List<Pair<Int, String>>): List<CatchUpLine> = digest.mapNotNull { (m, say) ->
        val i = m - 1
        val line = t.lines.getOrNull(i) ?: return@mapNotNull null
        if (say.length !in 4..90 || ChatLayout.isUiStamp(line.text)) return@mapNotNull null
        val numbers = Regex("\\d+").findAll(say).map { it.value }.toList()
        if (numbers.any { it !in line.text }) return@mapNotNull null
        CatchUpLine(say, i)
    }.distinctBy { it.say.lowercase() }.take(3)
}
