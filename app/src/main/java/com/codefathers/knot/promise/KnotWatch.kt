package com.codefathers.knot.promise

import android.content.Context
import android.util.Log
import com.codefathers.knot.knots.KnotDatabase
import com.codefathers.knot.ui.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * Tells the parts of Knot that live outside the app (the home-screen widget, the right-place
 * nudge) that knots changed. It listens to Room's own change signal, so every write counts,
 * whoever made it, and it costs nothing while nothing changes.
 */
object KnotWatch {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(FlowPreview::class)
    fun start(context: Context, db: KnotDatabase) {
        val app = context.applicationContext
        scope.launch {
            db.invalidationTracker.createFlow("knots", emitInitialState = false)
                .debounce(400)
                .collect { changed(app) }
        }
    }

    fun changed(context: Context) {
        runCatching { TodayWidget.refresh(context) }.onFailure { Log.w("Knot.Watch", "widget: ${it.javaClass.simpleName}") }
        runCatching { com.codefathers.knot.act.place.RightPlace.retarget(context) }.onFailure { Log.w("Knot.Watch", "right place: ${it.javaClass.simpleName}") }    }
}
