package com.codefathers.knot.ui.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.codefathers.knot.KnotApp
import com.codefathers.knot.MainActivity
import com.codefathers.knot.R
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.promise.Reminders
import com.codefathers.knot.understand.tier0.fmtDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * "Today" on the home screen: what's late and what's due today, from the ledger. Tapping a row
 * opens that knot. It redraws only when knots change, at midnight, or when a timed knot turns late:
 * no periodic updates and nothing running in between.
 */
class TodayWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redrawAsync(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REDRAW, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED -> redrawAsync(context)
        }
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(redrawIntent(context))
    }

    private fun redrawAsync(context: Context) {
        val done = goAsync()
        scope.launch {
            try { TodayWidgetDraw.draw(context.applicationContext) } finally { done.finish() }
        }
    }

    companion object {
        const val ACTION_REDRAW = "com.codefathers.knot.widget.REDRAW"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Knots changed: redraw if a widget is on the home screen (a cheap check when none is). */
        fun refresh(context: Context) {
            if (ids(context).isEmpty()) return
            scope.launch { TodayWidgetDraw.draw(context.applicationContext) }
        }

        internal fun ids(context: Context): IntArray = runCatching {
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
        }.getOrDefault(IntArray(0))

        internal fun redrawIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 7301,
            Intent(context, TodayWidget::class.java).setAction(ACTION_REDRAW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

internal object TodayWidgetDraw {
    private const val TAG = "Knot.Widget"
    private val ROWS = listOf(
        Triple(R.id.row0, R.id.row0_title, R.id.row0_line) to R.id.row0_dot,
        Triple(R.id.row1, R.id.row1_title, R.id.row1_line) to R.id.row1_dot,
        Triple(R.id.row2, R.id.row2_title, R.id.row2_line) to R.id.row2_dot,
        Triple(R.id.row3, R.id.row3_title, R.id.row3_line) to R.id.row3_dot,
    )

    suspend fun draw(context: Context) {
        val ids = TodayWidget.ids(context)
        if (ids.isEmpty()) return
        val open = runCatching { KnotApp.instance.repository.openWithDue() }.getOrElse {
            Log.w(TAG, "couldn't read knots: ${it.javaClass.simpleName}")
            return
        }
        val now = LocalDateTime.now()
        val pick = TodayDues.pick(open, now, max = ROWS.size)
        val views = views(context, pick, now)
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
        armNextRedraw(context, TodayDues.nextRedraw(open, now))
        Log.i(TAG, "drawn rows=${pick.rows.size} more=${pick.more} next=${pick.next != null}")
    }

    private fun views(context: Context, pick: TodayDues.Pick, now: LocalDateTime): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_today)
        v.setTextViewText(R.id.widget_date, fmtDay(now.toLocalDate()))
        v.setTextViewText(
            R.id.widget_summary,
            when {
                pick.rows.isEmpty() -> "All loose for today"
                else -> listOfNotNull(
                    pick.dueToday.takeIf { it > 0 }?.let { "$it due today" },
                    pick.late.takeIf { it > 0 }?.let { "$it late" },
                ).joinToString(" · ")
            },
        )
        v.setOnClickPendingIntent(R.id.widget_root, openApp(context, null))

        for ((i, slot) in ROWS.withIndex()) {
            val (ids, dot) = slot
            val (row, title, line) = ids
            val r = pick.rows.getOrNull(i)
            if (r == null) { v.setViewVisibility(row, View.GONE); continue }
            v.setViewVisibility(row, View.VISIBLE)
            v.setTextViewText(title, r.title)
            v.setTextViewText(line, r.line)
            tint(context, v, dot, "setImageTintList", "setColorFilter", if (r.direction == Direction.OwedToYou) R.color.widget_owed else R.color.widget_owe)
            tint(context, v, line, "setTextColor", "setTextColor", if (r.tone == TodayDues.Tone.Late) R.color.widget_late else R.color.widget_muted)
            v.setOnClickPendingIntent(row, openApp(context, r.id))
        }

        val empty = pick.rows.isEmpty()
        v.setViewVisibility(R.id.widget_empty, if (empty) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.widget_next, if (empty && pick.next != null) View.VISIBLE else View.GONE)
        pick.next?.let { n ->
            v.setTextViewText(R.id.widget_next, "Next: ${n.title} · ${n.line.substringAfterLast(" · ")}")
            v.setOnClickPendingIntent(R.id.widget_next, openApp(context, n.id))
        }
        v.setViewVisibility(R.id.widget_more, if (pick.more > 0) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.widget_more, "+${pick.more} more in Knot")
        return v
    }

    /** Day and night colours from resources, so the widget follows the home screen's theme. */
    private fun tint(context: Context, v: RemoteViews, id: Int, method: String, oldMethod: String, color: Int) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setColorStateList(id, method, android.content.res.ColorStateList.valueOf(context.getColor(color)), nightList(context, color))
        } else {
            v.setInt(id, oldMethod, context.getColor(color))
        }
    }

    private fun nightList(context: Context, color: Int): android.content.res.ColorStateList {
        val night = android.content.res.Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        return android.content.res.ColorStateList.valueOf(context.createConfigurationContext(night).getColor(color))
    }

    private fun openApp(context: Context, id: Long?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (id != null) intent.putExtra(Reminders.EXTRA_ID, id)
        return PendingIntent.getActivity(context, 7400 + (id ?: 0L).toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** A non-waking alarm: if the phone is asleep at midnight, the widget redraws when it wakes. */
    private fun armNextRedraw(context: Context, at: LocalDateTime) {
        val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, ms, TodayWidget.redrawIntent(context))
    }
}
