package com.codefathers.knot.understand.router

/** One function call the model asked for. Arguments are raw strings, checked later. */
data class FnCall(val name: String, val args: Map<String, String>)

/**
 * FunctionGemma writes its calls as text:
 *   <start_function_call>call:save_bill{amount:<escape>₹1,420<escape>}<end_function_call>
 * LiteRT-LM leaves Message.toolCalls empty for this model file, so we read the text ourselves.
 * A call cut off by the token limit (no end tag) still counts if its name is complete.
 */
object FunctionCalls {

    private const val ESC = "<escape>"
    private val CALL = Regex("""call:([A-Za-z_][A-Za-z0-9_]*)\s*\{""")

    fun parse(raw: String): List<FnCall> {
        val out = ArrayList<FnCall>()
        var from = 0
        while (true) {
            val m = CALL.find(raw, from) ?: break
            val bodyStart = m.range.last + 1
            val end = closingBrace(raw, bodyStart)
            val body = raw.substring(bodyStart, if (end < 0) raw.length else end)
            out += FnCall(m.groupValues[1], args(body))
            from = if (end < 0) raw.length else end + 1
        }
        return out
    }

    /** The "}" that closes the call, skipping anything inside <escape>…<escape>. */
    private fun closingBrace(s: String, start: Int): Int {
        var i = start
        while (i < s.length) {
            if (s.startsWith(ESC, i)) {
                val close = s.indexOf(ESC, i + ESC.length)
                if (close < 0) return -1
                i = close + ESC.length
                continue
            }
            if (s[i] == '}') return i
            i++
        }
        return -1
    }

    private fun args(body: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < body.length) {
            while (i < body.length && (body[i] == ',' || body[i].isWhitespace())) i++
            val colon = body.indexOf(':', i)
            if (colon < 0) break
            val key = body.substring(i, colon).trim().trim('"')
            var j = colon + 1
            val value: String
            if (body.startsWith(ESC, j)) {
                val close = body.indexOf(ESC, j + ESC.length)
                value = if (close < 0) body.substring(j + ESC.length) else body.substring(j + ESC.length, close)
                j = if (close < 0) body.length else close + ESC.length
            } else {
                val comma = body.indexOf(',', j).let { if (it < 0) body.length else it }
                value = body.substring(j, comma).trim().trim('"')
                j = comma
            }
            if (key.isNotEmpty()) out[key] = value.trim()
            i = j
        }
        return out
    }
}
