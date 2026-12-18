package com.codefathers.knot.understand.audio

import kotlin.math.sqrt

/**
 * Decides when someone has finished talking, from the loudness of 100 ms chunks. The first
 * few chunks set the room's noise floor; speech is anything well above it. We stop after a
 * pause once there's been speech, give up if nobody speaks, and never go past one clip.
 */
class Ears(
    private val chunkMs: Int = 100,
    private val pauseMs: Int = 1_600,
    private val waitMs: Int = 8_000,
    private val maxMs: Int = 30_000,
) {
    enum class Say { Listening, Done, Nothing, Full }

    private var heard = 0
    private var floor = 0f
    private var floorChunks = 0
    private var speechMs = 0
    private var quietMs = 0

    /** Loudness of the last chunk, 0..1, for the level meter. */
    var level = 0f
        private set
    val spoke get() = speechMs >= 300
    /** For the log: the room's floor and the loudest chunk so far. */
    var peak = 0f
        private set
    val noiseFloor get() = floor

    fun feed(chunk: FloatArray, n: Int = chunk.size): Say {
        val r = rms(chunk, n)
        if (r > peak) peak = r
        level = (r * 8f).coerceIn(0f, 1f)
        heard += chunkMs
        if (floorChunks < 3) {
            floor = (floor * floorChunks + r) / (floorChunks + 1)
            floorChunks++
        }
        val speaking = r > maxOf(MIN, floor * 2.5f)
        if (speaking) { speechMs += chunkMs; quietMs = 0 } else quietMs += chunkMs
        return when {
            heard >= maxMs -> Say.Full
            spoke && quietMs >= pauseMs -> Say.Done
            !spoke && heard >= waitMs -> Say.Nothing
            else -> Say.Listening
        }
    }

    companion object {
        private const val MIN = 0.012f
        fun rms(x: FloatArray, n: Int = x.size): Float {
            if (n <= 0) return 0f
            var s = 0.0
            for (i in 0 until n) s += x[i] * x[i]
            return sqrt(s / n).toFloat()
        }
    }
}
