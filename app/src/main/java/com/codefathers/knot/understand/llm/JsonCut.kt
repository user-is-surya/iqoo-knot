package com.codefathers.knot.understand.llm

import org.json.JSONObject

/**
 * Pulls a JSON object out of model output that may have junk around it (on the GPU the model
 * sometimes writes a stray `{"` first, or wraps the JSON in a code fence).
 */
object JsonCut {

    /** The first balanced object that contains [key] and parses, or null. */
    fun firstObject(raw: String, key: String): JSONObject? =
        candidates(raw, key).firstNotNullOfOrNull { runCatching { JSONObject(it) }.getOrNull() }

    /** Balanced `{...}` spans that hold [key], in order. Pure, so it can be unit tested. */
    fun candidates(raw: String, key: String): Sequence<String> = sequence {
        var from = 0
        while (true) {
            val k = raw.indexOf("\"$key\"", from)
            if (k < 0) break
            val start = raw.lastIndexOf('{', k)
            if (start < 0) break
            val end = balancedEnd(raw, start)
            if (end > 0) yield(raw.substring(start, end + 1))
            from = k + key.length
        }
    }

    /**
     * The objects of the array under [arrayKey] that are complete so far, while the model is still
     * writing. Called again with more text, it returns the same items plus any new ones.
     */
    fun completedItems(raw: String, arrayKey: String): List<String> {
        val k = raw.indexOf("\"$arrayKey\"")
        if (k < 0) return emptyList()
        val open = raw.indexOf('[', k)
        if (open < 0) return emptyList()
        val out = ArrayList<String>()
        var i = open + 1
        while (i < raw.length) {
            val c = raw[i]
            if (c == ']') break
            if (c == '{') {
                val end = balancedEnd(raw, i)
                if (end < 0) break
                out += raw.substring(i, end + 1)
                i = end + 1
                continue
            }
            i++
        }
        return out
    }

    private fun balancedEnd(s: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until s.length) {
            val c = s[i]
            when {
                escaped -> escaped = false
                c == '\\' && inString -> escaped = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '{' -> depth++
                c == '}' -> if (--depth == 0) return i
            }
        }
        return -1
    }
}

fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
