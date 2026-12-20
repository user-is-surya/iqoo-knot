package com.codefathers.knot

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.codefathers.knot.promise.Reminders
import com.codefathers.knot.ui.ledger.LedgerScreen
import com.codefathers.knot.ui.settings.SettingsScreen
import com.codefathers.knot.ui.ask.AskScreen
import com.codefathers.knot.ui.theme.KnotTheme

// FragmentActivity: the fingerprint prompt for private knots needs one
class MainActivity : FragmentActivity() {
    /** A knot to open, when we came here from its reminder. */
    private val openId = mutableStateOf<Long?>(null)
    private val screen = mutableStateOf("ledger")
    /** Where Setup and the Demo kit go back to: home when opened from home, else Settings. */
    private val backTo = mutableStateOf("settings")
    /** "SignUp|Spotify|Work" from a spoken command. */
    private val pilotStart = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // design comparison only: adb shell am start -S -n .../.MainActivity --es knot_look ink|paper
        intent?.getStringExtra("knot_look")?.let {
            com.codefathers.knot.ui.theme.LookPref.set(this, if (it == "ink") com.codefathers.knot.ui.theme.LookStyle.Ink else com.codefathers.knot.ui.theme.LookStyle.Paper)
        }
        val prefs = getSharedPreferences("knot", MODE_PRIVATE)
        if (!prefs.getBoolean("setup_seen", false) && !com.codefathers.knot.ui.onboarding.Setup.allRequiredDone(this)) screen.value = "setup"
        take(intent)
        setContent {
            KnotTheme {
                when (screen.value) {
                    "setup" -> com.codefathers.knot.ui.onboarding.SetupScreen(
                        onDone = {
                            val first = !prefs.getBoolean("setup_seen", false)
                            prefs.edit().putBoolean("setup_seen", true).apply(); screen.value = if (first) "ledger" else backTo.value
                        },
                        fromSettings = prefs.getBoolean("setup_seen", false),
                    )
                    "settings" -> SettingsScreen(onBack = { screen.value = "ledger" }, onOpen = { backTo.value = "settings"; screen.value = it })
                    "privacy" -> com.codefathers.knot.ui.trust.PrivacyScreen(onBack = { screen.value = "settings" })
                    "lab" -> com.codefathers.knot.ui.trust.LabScreen(onBack = { screen.value = "settings" })
                    "fill" -> com.codefathers.knot.ui.settings.FillScreen(onBack = { screen.value = "settings" })
                    "spot" -> com.codefathers.knot.ui.settings.SpotAppsScreen(onBack = { screen.value = "settings" })
                    "activity" -> com.codefathers.knot.ui.trust.ActivityScreen(onBack = { screen.value = "settings" }, onOpenKnot = { id -> openId.value = id; screen.value = "ledger" })
                    "pilot" -> com.codefathers.knot.ui.pilot.PilotScreen(onBack = { screen.value = "ledger"; pilotStart.value = null }, start = pilotStart.value, onEditPersonas = { screen.value = "fill" })
                    "demo" -> com.codefathers.knot.ui.settings.DemoScreen(onBack = { screen.value = backTo.value }, onOpen = { screen.value = it })
                    "ask" -> AskScreen(onBack = { screen.value = "ledger" }, onOpenKnot = { id -> openId.value = id; screen.value = "ledger" })
                    else -> LedgerScreen(
                        openId.value, onOpened = { openId.value = null },
                        onSettings = { screen.value = "settings" }, onAsk = { screen.value = "ask" }, onPilot = { screen.value = "pilot" },
                        onSetup = { backTo.value = "ledger"; screen.value = "setup" },
                        onDemo = { backTo.value = "ledger"; screen.value = "demo" },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent?) {
        val id = intent?.getLongExtra(Reminders.EXTRA_ID, -1L) ?: -1L
        if (id > 0) { openId.value = id; screen.value = "ledger" }
        intent?.getStringExtra(EXTRA_PILOT)?.let { pilotStart.value = it; screen.value = "pilot" }
        // adb or a launcher shortcut can open one screen directly (the Demo kit when filming)
        intent?.getStringExtra(EXTRA_SCREEN)?.takeIf { it in setOf("demo", "ask", "pilot", "settings", "setup") }?.let { screen.value = it }
    }

    companion object { const val EXTRA_PILOT = "knot.pilot"; const val EXTRA_SCREEN = "knot.screen" }
}
