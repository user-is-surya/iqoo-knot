package com.codefathers.knot.understand.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A voice note (WhatsApp's Opus, m4a, mp3, wav...) decoded on the phone into what Gemma hears
 * best: 16 kHz mono, in clips of at most 30 seconds.
 */
object VoiceNote {

    private val SELF = listOf(
        Regex("""(?i:\b(?:this is|it's|it is|i am|i'm|myself|hi,? i'm)\s+)(\p{Lu}\p{L}+)"""),
        Regex("""\b(\p{Lu}\p{L}+)\s+(?i:here)\b"""),
        Regex("""(?i:\b(?:main|mai|naan|nan)\s+)(\p{Lu}\p{L}+)\s+(?i:bol|pes|speaking)"""),
    )
    private val NOT_NAMES = setOf(
        "I", "Not", "Just", "Going", "Sure", "Sorry", "Calling", "Back", "Also", "Your", "The", "This",
        "Ok", "Okay", "Free", "Busy", "Done", "Still", "Really", "Very", "So", "Here", "There", "Coming", "On",
        "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday", "Today", "Tomorrow",
    )

    /**
     * Who is talking in a voice note, when they say so near the start ("this is Arjun",
     * "Arjun here", "main Arjun bol raha hoon"). Null means we don't know, and the note is
     * read as the user's own.
     */
    fun speaker(text: String): String? {
        val head = text.take(90)
        return SELF.firstNotNullOfOrNull { r ->
            r.findAll(head).map { it.groupValues[1] }.firstOrNull { it.length >= 2 && it !in NOT_NAMES }
        }
    }
    private const val TAG = "Knot.Voice"
    const val RATE = 16_000
    const val CLIP_SECONDS = 30
    /** Long notes are cut here: a reminder rarely needs more than three minutes. */
    const val MAX_SECONDS = 180

    data class Decoded(val clips: List<ByteArray>, val seconds: Double)

    /** Decodes and returns WAV clips, or null when the file can't be read as audio. */
    fun decode(context: Context, uri: Uri): Decoded? = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return null
            ex.selectTrack(track)
            val inFmt = ex.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
            var rate = inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var float = false
            val mono = FloatList()
            try {
                codec.configure(inFmt, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> codec.outputFormat.let { f ->
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            Pcm.downmix(buf, channels, float, mono)
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                            if (mono.size > rate.toLong() * MAX_SECONDS) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }; codec.release()
            }
            val samples = Pcm.resample(mono.toArray(), rate, RATE)
            val clips = Pcm.clips(samples, RATE * CLIP_SECONDS).map { Pcm.wav(it, RATE) }
            Log.i(TAG, "decoded rate=$rate ch=$channels float=$float seconds=${"%.1f".format(samples.size / RATE.toDouble())} clips=${clips.size}")
            Decoded(clips, samples.size / RATE.toDouble())
        } finally {
            ex.release()
        }
    }.onFailure { Log.w(TAG, "decode failed: ${it.javaClass.simpleName}: ${it.message?.take(100)}") }.getOrNull()
}

/** A growable float array without boxing. */
class FloatList {
    private var a = FloatArray(1 shl 16)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == a.size) a = a.copyOf(a.size * 2)
        a[size++] = v
    }

    fun toArray(): FloatArray = a.copyOf(size)
}

/** Plain PCM maths, kept free of Android so it can be tested. */
object Pcm {
    /** Interleaved 16-bit or float PCM -> mono floats in -1..1, appended to [out]. */
    fun downmix(buf: ByteBuffer, channels: Int, float: Boolean, out: FloatList) {
        val ch = channels.coerceAtLeast(1)
        if (float) {
            val f = buf.asFloatBuffer()
            while (f.remaining() >= ch) { var s = 0f; repeat(ch) { s += f.get() }; out.add(s / ch) }
        } else {
            val sh = buf.asShortBuffer()
            while (sh.remaining() >= ch) { var s = 0f; repeat(ch) { s += sh.get() / 32768f }; out.add(s / ch) }
        }
    }

    /** Linear resampling with a simple box filter when going down (speech doesn't need more). */
    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || x.isEmpty()) return x
        val n = (x.size.toLong() * to / from).toInt()
        val step = from.toDouble() / to
        val half = if (from > to) (step / 2).toInt() else 0
        return FloatArray(n) { i ->
            val pos = i * step
            val j = pos.toInt()
            if (half > 0) {
                var s = 0f; var c = 0
                for (k in (j - half).coerceAtLeast(0)..(j + half).coerceAtMost(x.size - 1)) { s += x[k]; c++ }
                s / c
            } else {
                val f = (pos - j).toFloat()
                val a = x[j.coerceAtMost(x.size - 1)]
                val b = x[(j + 1).coerceAtMost(x.size - 1)]
                a + (b - a) * f
            }
        }
    }

    /** Clips of at most [max] samples; a tiny tail (< 1 s) joins the clip before it if it fits. */
    fun clips(x: FloatArray, max: Int): List<FloatArray> {
        if (x.size <= max) return listOf(x)
        val out = ArrayList<FloatArray>()
        var i = 0
        while (i < x.size) { out += x.copyOfRange(i, minOf(x.size, i + max)); i += max }
        return out
    }

    /** 16-bit mono WAV. */
    fun wav(x: FloatArray, rate: Int): ByteArray {
        val data = x.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        for (v in x) b.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        return b.array()
    }
}
