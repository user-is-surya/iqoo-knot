package com.codefathers.knot.knots

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateKnotsTest {
    private fun knot(refs: String = "", sensitive: Boolean = false) = Knot(
        type = CardType.Wifi, direction = Direction.None, title = "Rahul home wifi", refs = refs,
        baseAt = 0, baseFromMessage = false, sourceText = "", createdAt = 0, updatedAt = 0, sensitive = sensitive,
    )

    @Test fun aWifiPasswordIsPrivateByItself() {
        assertTrue(PrivateKnots.mark(knot("WifiName:Rahul_Home\nWifiPassword:sunflower@42")).sensitive)
        assertFalse(PrivateKnots.mark(knot("WifiName:Rahul_Home")).sensitive)
        assertTrue(PrivateKnots.mark(knot(sensitive = true)).sensitive)
    }

    @Test fun onlyPrivateKnotsLock() {
        PrivateKnots.lockNow()
        assertTrue(PrivateKnots.isLocked(knot(sensitive = true)))
        assertFalse(PrivateKnots.isLocked(knot()))
    }
}
