package com.codefathers.knot.understand.llm

import android.content.Context

/**
 * The user's pick in Settings: which Gemma and which chip runs it. "auto" lets Knot decide from
 * the phone (see [DeviceProfile]). Kept in plain prefs because the loader reads it synchronously.
 */
data class ModelChoice(
    /** auto, e4b or e2b */
    val model: String = AUTO,
    /** auto, npu, gpu or cpu */
    val proc: String = AUTO,
    /** Auto mode tried E4B here and it was too slow, so it uses E2B. */
    val bigTooSlow: Boolean = false,
) {
    companion object {
        const val AUTO = "auto"
        private const val PREFS = "llm_choice"

        fun read(context: Context): ModelChoice {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return ModelChoice(
                model = p.getString("model", AUTO) ?: AUTO,
                proc = p.getString("proc", AUTO) ?: AUTO,
                bigTooSlow = p.getBoolean("big_too_slow", false),
            )
        }

        fun setModel(context: Context, value: String) = edit(context) { putString("model", value) }

        fun setProc(context: Context, value: String) = edit(context) { putString("proc", value) }

        fun markBigTooSlow(context: Context, value: Boolean) = edit(context) { putBoolean("big_too_slow", value) }

        private fun edit(context: Context, block: android.content.SharedPreferences.Editor.() -> Unit) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply(block).apply()
            Gemma.releaseNow() // the next read loads the new pick
        }
    }
}
