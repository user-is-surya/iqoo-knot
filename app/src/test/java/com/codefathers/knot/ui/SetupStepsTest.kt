package com.codefathers.knot.ui

import android.app.AppOpsManager
import android.content.pm.PackageInstaller
import com.codefathers.knot.ui.onboarding.PhoneBrand
import com.codefathers.knot.ui.onboarding.SetupStep
import com.codefathers.knot.ui.onboarding.SetupSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStepsTest {
    @Test fun brandFromManufacturer() {
        assertEquals(PhoneBrand.Samsung, SetupSteps.brandOf("samsung"))
        assertEquals(PhoneBrand.Samsung, SetupSteps.brandOf("Samsung"))
        assertEquals(PhoneBrand.Vivo, SetupSteps.brandOf("vivo"))
        assertEquals(PhoneBrand.Vivo, SetupSteps.brandOf("iQOO"))
        assertEquals(PhoneBrand.Other, SetupSteps.brandOf("Google"))
        assertEquals(PhoneBrand.Other, SetupSteps.brandOf(null))
    }

    @Test fun orderIsByImportance() {
        assertEquals(
            listOf(SetupStep.Reminders, SetupStep.Reader, SetupStep.HoldKey, SetupStep.Untie, SetupStep.Model),
            SetupStep.entries.toList(),
        )
        assertFalse(SetupStep.Untie.required)
        assertEquals(4, SetupStep.entries.count { it.required })
    }

    @Test fun nextOpenSkipsDoneAndSkipped() {
        val states = mapOf(SetupStep.Reminders to true, SetupStep.Reader to false, SetupStep.HoldKey to false)
        assertEquals(SetupStep.Reader, SetupSteps.nextOpen(states))
        assertEquals(SetupStep.HoldKey, SetupSteps.nextOpen(states, setOf(SetupStep.Reader)))
        assertNull(SetupSteps.nextOpen(SetupStep.entries.associateWith { true }))
    }

    @Test fun countsDone() {
        assertEquals(2, SetupSteps.count(listOf(true, false, true, false)))
        assertEquals(0, SetupSteps.count(emptyList()))
    }

    @Test fun restrictedSettings() {
        // before Android 13 there's no such thing
        assertFalse(SetupSteps.restrictedFrom(32, AppOpsManager.MODE_ERRORED, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE))
        // the app op decides when it says something
        assertTrue(SetupSteps.restrictedFrom(33, AppOpsManager.MODE_ERRORED, null))
        assertFalse(SetupSteps.restrictedFrom(34, AppOpsManager.MODE_ALLOWED, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE))
        // otherwise: installed from a file or a download
        assertTrue(SetupSteps.restrictedFrom(35, AppOpsManager.MODE_DEFAULT, PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE))
        assertTrue(SetupSteps.restrictedFrom(36, null, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE))
        assertFalse(SetupSteps.restrictedFrom(36, AppOpsManager.MODE_DEFAULT, PackageInstaller.PACKAGE_SOURCE_STORE))
        assertFalse(SetupSteps.restrictedFrom(36, null, null))
    }

    @Test fun holdKeyWordsPerBrand() {
        assertTrue(SetupSteps.copy(SetupStep.HoldKey, PhoneBrand.Samsung).title.contains("side key"))
        assertTrue(SetupSteps.copy(SetupStep.HoldKey, PhoneBrand.Vivo).title.contains("tile"))
        assertTrue(SetupSteps.copy(SetupStep.HoldKey, PhoneBrand.Other).title.contains("tile"))
        assertTrue(SetupSteps.missedHint(SetupStep.HoldKey, PhoneBrand.Samsung, false, 36).contains("Digital assistant"))
        assertTrue(SetupSteps.missedHint(SetupStep.HoldKey, PhoneBrand.Vivo, false, 36).contains("Add tile"))
        assertTrue(SetupSteps.missedHint(SetupStep.HoldKey, PhoneBrand.Vivo, false, 30).contains("pencil"))
        assertTrue(SetupSteps.firstKnot(PhoneBrand.Samsung)[1].contains("side key"))
        assertTrue(SetupSteps.firstKnot(PhoneBrand.Vivo)[1].contains("Quick Settings"))
    }

    @Test fun readerHintExplainsRestricted() {
        assertTrue(SetupSteps.missedHint(SetupStep.Reader, PhoneBrand.Other, true, 36).contains("restricted settings"))
        assertFalse(SetupSteps.missedHint(SetupStep.Reader, PhoneBrand.Other, false, 36).contains("restricted"))
    }

    @Test fun copyIsPlain() {
        val banned = listOf("—", "seamless", "revolutionary", "empower", "leverage", "robust", "cutting-edge")
        val all = PhoneBrand.entries.flatMap { b ->
            SetupStep.entries.flatMap { s ->
                val c = SetupSteps.copy(s, b)
                listOf(c.title, c.why, c.button, SetupSteps.missedHint(s, b, true, 36), SetupSteps.missedHint(s, b, false, 30))
            } + SetupSteps.firstKnot(b)
        }
        for (text in all) for (w in banned) assertFalse("\"$w\" in: $text", text.contains(w, ignoreCase = true))
        // one sentence of why, kept short
        for (b in PhoneBrand.entries) for (s in SetupStep.entries) assertTrue(SetupSteps.copy(s, b).why.length <= 160)
    }

    @Test fun noPopupMeansAndroidRefusedByItself() {
        assertTrue(SetupSteps.noPopupShown(1_000, 1_200))
        assertFalse(SetupSteps.noPopupShown(1_000, 4_000))
        // never asked: nothing to judge
        assertFalse(SetupSteps.noPopupShown(0, 100))
    }

    @Test fun samsungGetsTheTapsForTheAccessibilityPage() {
        val taps = SetupSteps.howTo(SetupStep.Reader, PhoneBrand.Samsung)
        assertEquals(3, taps.size)
        assertTrue(taps[0].contains("Installed apps"))
        assertTrue(taps[1].contains("Knot screen reading"))
        assertTrue(SetupSteps.howTo(SetupStep.HoldKey, PhoneBrand.Samsung).any { it.contains("Change") })
        assertTrue(SetupSteps.howTo(SetupStep.Reminders, PhoneBrand.Samsung).isEmpty())
    }

    @Test fun samsungFirstKnotMentionsTheMenuDots() {
        assertTrue(SetupSteps.firstKnot(PhoneBrand.Samsung)[1].contains("⋮"))
        assertTrue(SetupSteps.firstKnot(PhoneBrand.Other).last().contains("Tie it"))
    }

    @Test fun modelCopyHasNoModelNames() {
        for (b in PhoneBrand.entries) {
            val c = SetupSteps.copy(SetupStep.Model, b)
            for (w in listOf("Gemma", "E2B", "E4B", "GPU", "Hugging")) {
                assertFalse(c.why.contains(w)); assertFalse(c.title.contains(w))
            }
        }
    }
}
