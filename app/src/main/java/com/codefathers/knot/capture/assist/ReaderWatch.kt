package com.codefathers.knot.capture.assist

import android.content.Context
import com.codefathers.knot.ui.onboarding.Setup

/**
 * Android turns an accessibility service off when its app is updated or force stopped. Knot
 * remembers that screen reading was on once, so it can say plainly that it went off instead of
 * Hold to Knot and Get in, get out quietly doing nothing.
 */
object ReaderWatch {
    private const val PREFS = "knot_reader"
    private const val SEEN_ON = "seen_on"

    fun markOn(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(SEEN_ON, true).apply()
    }

    /** It was on before and is off now. Also notes "on" when it is on. */
    fun wasTurnedOff(context: Context): Boolean {
        if (Setup.readerOn(context)) { markOn(context); return false }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(SEEN_ON, false)
    }
}
