package com.codefathers.knot.ui.elder

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/** Elder mode's switches. Kept in plain prefs so the theme can read them at once, before the first frame. */
data class ElderPrefs(
    val on: Boolean = false,
    /** How much bigger text gets: 1.3 large, 1.5 larger. */
    val scale: Float = 1.3f,
    /** null = read each card in the language it was written in. */
    val lang: SpeakLang? = null,
    val slow: Boolean = true,
    /** Read a knot out as soon as it's opened. */
    val autoRead: Boolean = false,
)

object Elder {
    private const val FILE = "elder"
    private var state: MutableState<ElderPrefs>? = null

    /** One state for the whole process, so every Knot screen grows the moment the switch flips. */
    fun state(context: Context): MutableState<ElderPrefs> = state ?: synchronized(this) {
        state ?: mutableStateOf(load(context)).also { state = it }
    }

    fun current(context: Context): ElderPrefs = state(context).value

    fun set(context: Context, prefs: ElderPrefs) {
        state(context).value = prefs
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("on", prefs.on)
            .putFloat("scale", prefs.scale)
            .putString("lang", prefs.lang?.tag)
            .putBoolean("slow", prefs.slow)
            .putBoolean("auto_read", prefs.autoRead)
            .apply()
    }

    private fun load(context: Context): ElderPrefs {
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return ElderPrefs(
            on = p.getBoolean("on", false),
            scale = p.getFloat("scale", 1.3f),
            lang = SpeakLang.of(p.getString("lang", null)),
            slow = p.getBoolean("slow", true),
            autoRead = p.getBoolean("auto_read", false),
        )
    }
}
