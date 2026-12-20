package com.codefathers.knot.knots

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnotSourceTest {
    private fun knot(pkg: String?, label: String?, who: String? = null) = Knot(
        type = CardType.Refund, direction = Direction.OwedToYou, title = "Refund", counterparty = who,
        baseAt = 0, baseFromMessage = false, sourceText = "x", sourcePackage = pkg, sourceLabel = label,
        createdAt = 0, updatedAt = 0,
    )

    @Test fun knotItselfIsNotASource() {
        val k = KnotSource.withCleanSource(knot("com.codefathers.knot", "Knot"), "com.codefathers.knot")
        assertNull(k.sourceLabel)
        assertNull(k.sourcePackage)
    }

    @Test fun adbShellIsNotASource() {
        val k = KnotSource.withCleanSource(knot("com.android.shell", "Shell"), "com.codefathers.knot")
        assertNull(k.sourceLabel)
        assertNull(k.sourcePackage)
    }

    @Test fun realAppsStay() {
        val k = KnotSource.withCleanSource(knot("com.whatsapp", "WhatsApp"), "com.codefathers.knot")
        assertEquals("WhatsApp", k.sourceLabel)
        assertEquals("com.whatsapp", k.sourcePackage)
        // the Demo Shop shares our prefix but is its own app
        assertEquals("Demo Shop", KnotSource.withCleanSource(knot("com.codefathers.knotdemo", "Demo Shop"), "com.codefathers.knot").sourceLabel)
    }

    @Test fun logNamesTheOtherPartyFirst() {
        assertEquals("Refund, from Flipkart", KnotSource.logDetail(knot(null, null, who = "Flipkart")))
        assertEquals("Refund, from WhatsApp", KnotSource.logDetail(knot("com.whatsapp", "WhatsApp")))
        assertEquals("Refund", KnotSource.logDetail(knot(null, null)))
    }
}
