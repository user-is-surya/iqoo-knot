package com.codefathers.knot.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.featureStore by preferencesDataStore("features")

/** Knot's optional helpers. Each one can be switched off in Settings. */
enum class Feature(val key: String, val title: String, val blurb: String, val default: Boolean) {
    NightBrief("night_brief", "Night-before brief", "One quiet note at 9 PM with what's due tomorrow, instead of many pings.", true),
    DayPass("day_pass", "Day-of pass", "On the day of a show, trip or exam, the ticket waits on your lock screen. No digging through Gallery at the gate.", true),
    GroupCatchUp("catch_up", "Group catch-up", "In a busy group, Hold to Knot also says what changed and what's meant for you.", true),
    TrialGuard("trial_guard", "Free-trial trap guard", "Warns you two days before a free trial turns paid, a plan auto-renews or a return window closes.", true),
    SplitIt("split_it", "Split it", "\"Split 4 ways\" becomes an IOU for each friend, with a nudge ready to send.", true),
    PromiseRecord("promise_record", "Promise record", "Remembers who keeps their word: \"Flipkart refunds on time 4 of 5\".", true),
    UntieSms("untie_sms", "Untie from SMS", "When a credit SMS matches money you're owed, Knot unties it and tells you. Bank SMS are only checked for the amount, never saved.", false),
    PromiseSpotter("spotter", "Knot noticed a promise", "Spots promises in notifications from apps you pick and asks \"Tie it?\". Nothing is saved unless you tap. Banking apps are only checked for money coming back.", false),
    RightPlace("right_place", "Right place nudge", "Open Flipkart while a Flipkart refund is pending and a quiet note shows it. Knot is only told which app opened, never what's on screen.", false),
    ScreenshotSweeper("sweeper", "Screenshot sweeper", "Reads new screenshots on the phone and ties the tickets and bills in them. Once a ticket's day has passed, offers to clear it.", false),
    ;

    val pref get() = booleanPreferencesKey(key)
}

object Features {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Last known switches, for code that can't wait (UI). Receivers use [current]. */
    @Volatile var on: Set<Feature> = Feature.entries.filter { it.default }.toSet()
        private set

    fun flow(context: Context): Flow<Set<Feature>> = context.applicationContext.featureStore.data.map { p ->
        Feature.entries.filter { p[it.pref] ?: it.default }.toSet()
    }

    suspend fun current(context: Context): Set<Feature> = flow(context).first()

    fun start(context: Context) {
        scope.launch { flow(context).collect { on = it } }
        scope.launch { nameFlow(context).collect { myName = it.ifEmpty { null } } }
    }

    fun isOn(f: Feature) = f in on

    private val NAME = stringPreferencesKey("my_name")

    /** What friends call the user ("Surya, Surya B"), for spotting mentions. */
    @Volatile var myName: String? = null
        private set

    fun nameFlow(context: Context): Flow<String> = context.applicationContext.featureStore.data.map { it[NAME].orEmpty() }

    suspend fun setName(context: Context, name: String) {
        context.applicationContext.featureStore.edit { it[NAME] = name.trim() }
        myName = name.trim().ifEmpty { null }
    }

    suspend fun set(context: Context, f: Feature, enabled: Boolean) {
        context.applicationContext.featureStore.edit { it[f.pref] = enabled }
        on = if (enabled) on + f else on - f
        FeatureHooks.changed(context.applicationContext, f, enabled)
    }
}
