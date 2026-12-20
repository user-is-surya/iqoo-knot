package com.codefathers.knot.understand

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeaningTest {
    @Test fun packRoundTrips() {
        val v = floatArrayOf(0.1f, -2.5f, 3e-4f, 0f)
        assertArrayEquals(v, Meaning.unpack(Meaning.pack(v)), 0f)
    }

    @Test fun cosineBasics() {
        assertEquals(1f, Meaning.cosine(floatArrayOf(1f, 2f), floatArrayOf(2f, 4f)), 1e-6f)
        assertEquals(0f, Meaning.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6f)
        assertEquals(0f, Meaning.cosine(floatArrayOf(1f), floatArrayOf(1f, 2f)), 0f)
    }

    @Test fun nearestKeepsCloseOnesAndDropsUnrelated() {
        val q = floatArrayOf(1f, 0f, 0f)
        val vs = mapOf(
            1L to floatArrayOf(0.9f, 0.1f, 0f), // close
            2L to floatArrayOf(0.85f, 0.2f, 0.1f), // close too
            3L to floatArrayOf(0.1f, 1f, 0f), // far
        )
        assertEquals(listOf(1L, 2L), Meaning.nearest(q, vs).map { it.first })
        // nothing near: an empty answer, not the least bad card
        assertTrue(Meaning.nearest(floatArrayOf(0f, 0f, 1f), mapOf(3L to floatArrayOf(1f, 0f, 0.05f))).isEmpty())
    }

    @Test fun aQuestionThatMatchesNothingFindsNothing() {
        // every card about equally (un)related, as with "my flight to goa" on the phone
        val q = floatArrayOf(1f, 0f)
        fun at(c: Float) = floatArrayOf(c, kotlin.math.sqrt(1 - c * c))
        val flat = mapOf(1L to at(0.64f), 2L to at(0.61f), 3L to at(0.61f), 4L to at(0.60f), 5L to at(0.58f))
        assertTrue(Meaning.nearest(q, flat).isEmpty())
        // one card stands out: just that one
        val sharp = flat + (6L to at(0.80f))
        assertEquals(listOf(6L), Meaning.nearest(q, sharp).map { it.first })
    }

    @Test fun aLoneCardNeedsAClearMatch() {
        // one refund saved, "gas booking?" asked: about 0.6 alike, which is not an answer
        val q = floatArrayOf(1f, 0f)
        fun at(c: Float) = floatArrayOf(c, kotlin.math.sqrt(1 - c * c))
        assertTrue(Meaning.nearest(q, mapOf(1L to at(0.62f))).isEmpty())
        assertEquals(listOf(1L), Meaning.nearest(q, mapOf(1L to at(0.82f))).map { it.first })
    }

    @Test fun mergePutsAgreementFirst() {
        assertEquals(listOf(5L, 7L, 9L, 2L), Meaning.merge(listOf(7L, 5L, 9L), listOf(2L, 5L)))
    }
}
