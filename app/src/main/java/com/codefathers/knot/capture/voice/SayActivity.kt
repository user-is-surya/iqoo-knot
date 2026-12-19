package com.codefathers.knot.capture.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.codefathers.knot.capture.Capture
import com.codefathers.knot.capture.CaptureMode
import com.codefathers.knot.understand.ChatLine
import com.codefathers.knot.understand.audio.Ears
import com.codefathers.knot.understand.audio.FloatList
import com.codefathers.knot.understand.audio.Pcm
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.ui.sheet.SaySheet
import com.codefathers.knot.ui.sheet.SayState
import com.codefathers.knot.ui.theme.KnotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Say it to Knot": works over the lock screen. Records until you stop talking (30 s at most),
 * Gemma writes it down on the phone, then the usual sheet reads it as your own words. Nothing
 * saved is shown here except what you just said; anything else needs the phone unlocked.
 */
class SayActivity : ComponentActivity() {

    private var state by mutableStateOf(SayState.Listening)
    private var level by mutableFloatStateOf(0f)
    private var capture by mutableStateOf<Capture?>(null)
    private var stopNow = false
    private var recording: Job? = null

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listen() else state = SayState.NoMic
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        enableEdgeToEdge()
        // the model loads while you talk
        Gemma.warmUp(this, media = true)
        Log.i(TAG, "say opened locked=${locked()}")

        when {
            hasMic() -> listen()
            // the permission dialog can't show over the lock screen
            locked() -> state = SayState.NeedUnlock
            else -> askMic.launch(Manifest.permission.RECORD_AUDIO)
        }

        setContent {
            KnotTheme {
                val c = capture
                if (c != null) CaptureSheet(capture = c, onClose = { finish() })
                else SaySheet(
                    state = state, level = level,
                    onDone = { stopNow = true },
                    onUnlock = ::unlockThenAsk,
                    onClose = { stopNow = true; recording?.cancel(); finish() },
                )
            }
        }
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun unlockThenAsk() {
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { askMic.launch(Manifest.permission.RECORD_AUDIO) }
        })
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        state = SayState.Listening
        stopNow = false
        recording = lifecycleScope.launch {
            val t0 = SystemClock.elapsedRealtime()
            val samples = withContext(Dispatchers.IO) { record() }
            val spoken = samples?.size?.div(RATE.toDouble()) ?: 0.0
            Log.i(TAG, "recorded s=${"%.1f".format(spoken)} in_ms=${SystemClock.elapsedRealtime() - t0}")
            if (samples == null) { state = SayState.NoMic; return@launch }
            if (samples.isEmpty()) { state = SayState.Nothing; return@launch }
            state = SayState.Hearing
            val t1 = SystemClock.elapsedRealtime()
            val heard = withContext(Dispatchers.Default) { Gemma.hear(this@SayActivity, listOf(Pcm.wav(samples, RATE))) }
            Log.i(TAG, "heard chars=${heard?.length} ms=${SystemClock.elapsedRealtime() - t1}")
            if (heard.isNullOrBlank()) { state = SayState.Failed; return@launch }
            com.codefathers.knot.act.agent.PilotCommand.parse(heard)?.let { cmd ->
                Log.i(TAG, "heard a pilot command: ${cmd.goal} ${cmd.service} as ${cmd.persona}")
                startActivity(
                    android.content.Intent(this@SayActivity, com.codefathers.knot.MainActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(com.codefathers.knot.MainActivity.EXTRA_PILOT, "${cmd.goal.name}|${cmd.service}|${cmd.persona.orEmpty()}"),
                )
                finish(); return@launch
            }
            capture = Capture(
                CaptureMode.Remember, heard.trim(), true, null, "you said", System.currentTimeMillis(),
                // the user is talking: "I owe Arjun 300" is theirs to pay
                speaker = ChatLine.ME,
            )
        }
    }

    /** Mono 16 kHz floats until a pause, a tap on Done, or 30 s. Empty if nobody spoke; null if the mic failed. */
    @SuppressLint("MissingPermission")
    private suspend fun record(): FloatArray? {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, CHUNK * 4 * 4))
        }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return null
        val ears = Ears()
        val all = FloatList()
        val buf = FloatArray(CHUNK)
        try {
            rec.startRecording()
            while (kotlin.coroutines.coroutineContext.isActive && !stopNow) {
                var got = 0
                while (got < CHUNK) {
                    val n = rec.read(buf, got, CHUNK - got, AudioRecord.READ_BLOCKING)
                    if (n <= 0) return if (all.size > 0) all.toArray() else null
                    got += n
                }
                for (i in 0 until got) all.add(buf[i])
                val say = ears.feed(buf, got)
                level = ears.level
                if (say != Ears.Say.Listening) { Log.i(TAG, "stop=$say floor=${"%.4f".format(ears.noiseFloor)} peak=${"%.4f".format(ears.peak)}"); break }
            }
            return if (ears.spoke) all.toArray() else FloatArray(0)
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    companion object {
        private const val TAG = "Knot.Say"
        private const val RATE = 16_000
        private const val CHUNK = RATE / 10
    }
}
