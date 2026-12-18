package com.codefathers.knot.act

import com.codefathers.knot.act.place.AppInfo
import com.codefathers.knot.act.place.PlaceMatch
import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import com.codefathers.knot.knots.Knot
import com.codefathers.knot.knots.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceMatchTest {
    private val now = 1_800_000_000_000L
    private val day = 24 * 3_600_000L
    private val apps = listOf(
        AppInfo("com.flipkart.android", "Flipkart"),
        AppInfo("in.amazon.mShop.android.shopping", "Amazon Shopping"),
        AppInfo("cris.org.in.prs.ima", "IRCTC Rail Connect"),
        AppInfo("com.whatsapp", "WhatsApp"),
        AppInfo("in.swiggy.android", "Swiggy"),
        AppInfo("com.android.settings", "Settings"),
    )

    private var nextId = 1L
    private fun knot(
        who: String?, type: CardType = CardType.Refund, src: String? = null, due: Long? = now + 3 * day,
        status: Status = Status.Open, snoozed: Long? = null,
    ) = Knot(
        id = nextId++, type = type, direction = Direction.OwedToYou, title = "t", counterparty = who, dueAt = due,
        baseAt = 0, baseFromMessage = false, sourceText = "", sourcePackage = src, status = status,
        createdAt = 0, updatedAt = 0, snoozedUntil = snoozed,
    )

    @Test fun appNamesMatchTheOtherSide() {
        assertTrue(PlaceMatch.sameName("Flipkart", "Flipkart"))
        assertTrue(PlaceMatch.sameName("Amazon", "Amazon Shopping"))
        assertTrue(PlaceMatch.sameName("IRCTC", "IRCTC Rail Connect"))
        assertTrue(PlaceMatch.sameName("Swiggy Support", "Swiggy"))
        assertFalse(PlaceMatch.sameName("Arjun", "Flipkart"))
        assertFalse(PlaceMatch.sameName("EB", "EBay"))
        assertFalse(PlaceMatch.sameName("Amma", "Amazon Shopping"))
    }

    @Test fun capturedInAShopCountsButNotInAChat() {
        assertEquals(setOf("com.flipkart.android"), PlaceMatch.appsFor(knot(null, src = "com.flipkart.android"), apps))
        assertEquals(emptySet<String>(), PlaceMatch.appsFor(knot("Arjun", type = CardType.Iou, src = "com.whatsapp"), apps))
    }

    @Test fun targetsOnlyOpenSoonKnotsMostUrgentFirst() {
        val later = knot("Flipkart", due = now + 5 * day)
        val late = knot("Flipkart", due = now - day)
        val undated = knot("Flipkart", due = null)
        val farAway = knot("Amazon", due = now + 40 * day)
        val done = knot("Swiggy", status = Status.Done)
        val snoozed = knot("Swiggy", snoozed = now + day)
        val note = knot("Flipkart", type = CardType.Note)
        val t = PlaceMatch.targets(listOf(later, late, undated, farAway, done, snoozed, note), apps, now)
        assertEquals(setOf("com.flipkart.android"), t.keys)
        assertEquals(listOf(late.id, later.id, undated.id), t["com.flipkart.android"])
    }

    @Test fun trainTicketNudgesInIrctc() {
        val ticket = knot("IRCTC", type = CardType.Travel, due = now + 2 * day)
        assertEquals(setOf("cris.org.in.prs.ima"), PlaceMatch.targets(listOf(ticket), apps, now).keys)
    }

    @Test fun cooldownBetweenNudges() {
        assertTrue(PlaceMatch.mayNudge(null, now))
        assertFalse(PlaceMatch.mayNudge(now - 3_600_000L, now))
        assertTrue(PlaceMatch.mayNudge(now - PlaceMatch.COOLDOWN_MS, now))
    }
}
