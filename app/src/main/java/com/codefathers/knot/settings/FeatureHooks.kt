package com.codefathers.knot.settings

import android.content.Context
import com.codefathers.knot.KnotApp
import com.codefathers.knot.capture.sweep.Sweeper
import com.codefathers.knot.promise.DayPass
import com.codefathers.knot.promise.NightBrief
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What happens the moment a switch is flipped. */
object FeatureHooks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun changed(context: Context, f: Feature, on: Boolean) {
        when (f) {
            Feature.NightBrief -> if (on) NightBrief.schedule(context) else NightBrief.cancel(context)
            Feature.DayPass -> scope.launch {
                val open = KnotApp.instance.repository.openWithDue()
                open.forEach { if (on) DayPass.schedule(context, it) else DayPass.cancel(context, it.id) }
            }
            Feature.ScreenshotSweeper -> if (on) Sweeper.arm(context) else Sweeper.disarm(context)
            Feature.RightPlace -> com.codefathers.knot.act.place.RightPlace.retarget(context)
            else -> Unit
        }
    }

    /** At app start and after a reboot: put the background helpers back in place. */
    suspend fun restore(context: Context) {
        val on = Features.current(context)
        if (Feature.NightBrief in on) NightBrief.schedule(context) else NightBrief.cancel(context)
        if (Feature.ScreenshotSweeper in on) Sweeper.arm(context)
    }
}
