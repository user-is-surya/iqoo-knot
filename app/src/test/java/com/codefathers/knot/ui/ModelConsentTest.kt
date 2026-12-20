package com.codefathers.knot.ui

import com.codefathers.knot.ui.onboarding.ModelConsent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ModelConsentTest {
    @Test fun leftoverPartsAreDeletedAndModelsKept() {
        val a = Files.createTempDirectory("models-a").toFile()
        val b = Files.createTempDirectory("models-b").toFile()
        val part = File(a, "gemma.litertlm.part").apply { writeBytes(ByteArray(100)) }
        val model = File(b, "gemma.litertlm").apply { writeBytes(ByteArray(10)) }
        val freed = ModelConsent.cleanLeftovers(listOf(a, b, File(a, "missing")))
        assertEquals(100L, freed)
        assertFalse(part.exists())
        assertTrue(model.exists())
        a.deleteRecursively(); b.deleteRecursively()
    }
}
