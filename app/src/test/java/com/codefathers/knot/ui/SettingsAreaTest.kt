package com.codefathers.knot.ui

import com.codefathers.knot.act.agent.Goal
import com.codefathers.knot.ui.pilot.PilotRules
import com.codefathers.knot.ui.settings.SettingsLogic
import com.codefathers.knot.ui.settings.SettingsLogic.Untie
import com.codefathers.knot.ui.settings.SpotApps
import com.codefathers.knot.ui.trust.LabText
import com.codefathers.knot.ui.trust.PrivacyText
import com.codefathers.knot.ui.trust.cleanDetail
import com.codefathers.knot.understand.llm.DeviceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAreaTest {
    // ---- untie switch never says ON while Android blocks it
    @Test fun untieOffWhenSwitchedOff() {
        assertEquals(Untie.Off, SettingsLogic.untie(featureOn = false, smsGranted = true, listenerOn = true))
        assertFalse(SettingsLogic.untieChecked(Untie.Off))
    }

    @Test fun untieBlockedShowsOff() {
        val s = SettingsLogic.untie(featureOn = true, smsGranted = false, listenerOn = false)
        assertEquals(Untie.Blocked, s)
        assertFalse(SettingsLogic.untieChecked(s))
    }

    @Test fun untieWorksBySmsOrNotifications() {
        assertEquals(Untie.BySms, SettingsLogic.untie(true, smsGranted = true, listenerOn = false))
        assertEquals(Untie.ByNotifications, SettingsLogic.untie(true, smsGranted = false, listenerOn = true))
        assertTrue(SettingsLogic.untieChecked(Untie.BySms))
        assertTrue(SettingsLogic.untieChecked(Untie.ByNotifications))
        assertFalse(SettingsLogic.untieReadyNow(false, false))
        assertTrue(SettingsLogic.untieReadyNow(false, true))
    }

    @Test fun spotterNeedsNotificationAccess() {
        assertFalse(SettingsLogic.spotterChecked(featureOn = true, listenerOn = false))
        assertTrue(SettingsLogic.spotterChecked(featureOn = true, listenerOn = true))
    }

    // ---- privacy numbers stay short and honest
    @Test fun sizesUseUnitsThatFit() {
        assertEquals("0" to "bytes", PrivacyText.size(0))
        assertEquals("1" to "byte", PrivacyText.size(1))
        assertEquals("812" to "bytes", PrivacyText.size(812))
        assertEquals("4.2" to "KB", PrivacyText.size(4_200))
        assertEquals("29.5" to "MB", PrivacyText.size(29_487_493))
        assertEquals("2.39" to "GB", PrivacyText.size(2_386_877_044))
    }

    @Test fun sentLineNeverClaimsADownloadItCantSee() {
        assertTrue(PrivacyText.sentLine(false).contains("since you opened this page"))
        assertTrue(PrivacyText.sentLine(true).contains("download finished"))
    }

    // ---- lab
    @Test fun labMedianAndRunCount() {
        assertNull(LabText.median(emptyList()))
        assertEquals(5L, LabText.median(listOf(9, 5, 1)))
        assertEquals("1 run", LabText.runs(1))
        assertEquals("3 runs", LabText.runs(3))
    }

    @Test fun bigModelOnlyOnFlagships() {
        assertFalse(LabText.offerBig(DeviceProfile.Tier.MID, "auto"))
        assertTrue(LabText.offerBig(DeviceProfile.Tier.FLAGSHIP, "auto"))
        assertTrue(LabText.offerBig(DeviceProfile.Tier.MID, "e4b"))
        assertFalse(LabText.offerNpu(qualcomm = false, picked = "auto"))
        assertTrue(LabText.offerNpu(qualcomm = true, picked = "auto"))
    }

    // ---- activity
    @Test fun oldLogLinesDropKnotAsASource() {
        assertEquals("Refund", cleanDetail("Refund, from Knot"))
        assertEquals("Refund", cleanDetail("Refund, from Shell"))
        assertEquals("Refund, from Flipkart", cleanDetail("Refund, from Flipkart"))
        assertEquals("Event, from Knot Fill", cleanDetail("Event, from Knot Fill"))
        assertNull(cleanDetail(null))
    }

    // ---- apps list
    @Test fun clashingAppNamesGetTheMaker() {
        val out = SpotApps.label(listOf("com.google.android.apps.messaging" to "Messages", "com.samsung.android.messaging" to "Messages", "com.whatsapp" to "WhatsApp"))
        assertEquals("Messages (Google)", out[0].second)
        assertEquals("Messages (Samsung)", out[1].second)
        assertEquals("WhatsApp", out[2].second)
    }

    // ---- get in, get out
    @Test fun signUpNeedsNameAndEmail() {
        assertNotNull(PilotRules.missing(Goal.SignUp, "", "", ""))
        assertNotNull(PilotRules.missing(Goal.SignUp, "Asha", "", ""))
        assertNull(PilotRules.missing(Goal.SignUp, "Asha", "s@example.com", ""))
        assertNotNull(PilotRules.missing(Goal.LogIn, "Asha", "", ""))
        assertNull(PilotRules.missing(Goal.LogIn, "", "", "9876543210"))
        assertNull(PilotRules.missing(Goal.Cancel, "", "", ""))
    }

    @Test fun copyIsPlain() {
        val banned = listOf("seamless", "revolutionary", "empower", "leverage", "robust", "cutting-edge", "\u2014")
        val texts = listOf(PilotRules.sentLine(Goal.SignUp, "Spotify"), PilotRules.sentLine(Goal.Cancel, "Spotify"), PrivacyText.sentLine(true), PrivacyText.sentLine(false)) +
            listOfNotNull(PilotRules.missing(Goal.SignUp, "", "", ""))
        for (t in texts) for (b in banned) assertFalse("$b in $t", t.lowercase().contains(b))
    }
}
