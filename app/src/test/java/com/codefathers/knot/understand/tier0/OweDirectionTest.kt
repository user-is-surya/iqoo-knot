package com.codefathers.knot.understand.tier0

import com.codefathers.knot.knots.CardType
import com.codefathers.knot.knots.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "I owe you" and "you owe me" point the other way when someone else wrote them. */
class OweDirectionTest {

    private fun route(text: String, fromMe: Boolean?) = RulesRouter.route(text, Extractors.extract(text), fromMe)

    @Test fun iOweWrittenByMeIsYouOwe() {
        val r = route("I owe you 300, will give on Sunday", fromMe = true)
        assertEquals(CardType.Iou, r.type)
        assertEquals(Direction.YouOwe, r.direction)
        assertTrue(r.confident)
    }

    @Test fun iOweWrittenByArjunIsOwedToYou() {
        val r = route("I owe you 300, will give on Sunday", fromMe = false)
        assertEquals(CardType.Iou, r.type)
        assertEquals(Direction.OwedToYou, r.direction)
        assertTrue(r.confident)
        assertEquals(30_000L, r.bareAmountPaise)
    }

    @Test fun youOweMeWrittenBySomeoneElseIsYouOwe() {
        val r = route("bro you owe me 500 for the movie", fromMe = false)
        assertEquals(Direction.YouOwe, r.direction)
        assertTrue(r.confident)
    }

    @Test fun youOweMeWrittenByMeIsOwedToYou() {
        assertEquals(Direction.OwedToYou, route("you owe me 500 for the movie", fromMe = true).direction)
    }

    @Test fun unknownWriterKeepsTheOldReading() {
        // a selection with no sender: read as the user's own words, like before
        assertEquals(Direction.YouOwe, route("I owe Arjun 300", fromMe = null).direction)
        assertEquals(Direction.OwedToYou, route("you owe me 500", fromMe = null).direction)
    }

    @Test fun tanglishAndHindiFlipToo() {
        assertEquals(Direction.OwedToYou, route("naan tharanum 200 da, naalaiku", fromMe = false).direction)
        assertEquals(Direction.YouOwe, route("naan tharanum 200 da, naalaiku", fromMe = true).direction)
        assertEquals(Direction.OwedToYou, route("mujhe lautana hai 400", fromMe = false).direction)
    }

    @Test fun tamilScriptFlipsToo() {
        assertEquals(Direction.OwedToYou, route("உனக்கு 500 ரூபாய் தரணும், ஞாயிறு தரேன்", fromMe = false).direction)
        assertEquals(Direction.YouOwe, route("உனக்கு 500 ரூபாய் தரணும், ஞாயிறு தரேன்", fromMe = true).direction)
    }

    @Test fun someoneElseOwingTheWriterIsNotSure() {
        // Priya writes "Arjun owes me 300": that's between Arjun and Priya, so the rules don't claim it
        val r = route("Arjun owes me 300", fromMe = false)
        assertEquals(CardType.Iou, r.type)
        assertFalse(r.confident)
    }
}
