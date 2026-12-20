package com.codefathers.knot.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LabSpeedTest {
    @Test fun speedIsOverTheWholeRead() {
        // 350 chars = 100 tokens in 5 s = 20 tokens/s
        assertEquals(20.0, Lab.tokPerSec(350, 5_000)!!, 0.01)
    }

    @Test fun firstKnotNearTheEndNoLongerBlowsUp() {
        // the old maths divided by (ms - firstMs): 4 ms here, which gave thousands of tokens a second
        val r = Lab.Run(at = 0, kind = "read", model = "x", ms = 5_004, firstMs = 5_000, outChars = 175)
        assertEquals(10.0, r.approxTokPerSec!!, 0.1)
    }

    @Test fun tooLittleToMeasureIsUnknown() {
        assertNull(Lab.tokPerSec(null, 5_000))
        assertNull(Lab.tokPerSec(10, 5_000))
        assertNull(Lab.tokPerSec(500, 100))
        assertNull(Lab.tokPerSec(1_000_000, 1_000)) // can't be real on a phone
    }
}
