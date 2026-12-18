package com.codefathers.knot.ui.elder

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Reads cards aloud with the phone's own text-to-speech voices (on the phone, offline when the
 * voice is downloaded). The engine is started when asked and let go a minute after it goes quiet.
 */
object Voice {
    sealed interface Said {
        data object Ok : Said
        /** The phone has no voice for this language yet. */
        data class Missing(val lang: SpeakLang) : Said
        data object NoEngine : Said
    }

    private const val TAG = "Knot.Voice"
    private const val IDLE_MS = 60_000L
    private var tts: TextToSpeech? = null
    private val main = Handler(Looper.getMainLooper())
    private val release = Runnable { tts?.shutdown(); tts = null; Log.i(TAG, "released") }

    /** Which card is being read now, so its button can say "Stop". */
    val speaking = mutableStateOf<String?>(null)

    /** Call on the main thread. */
    suspend fun say(context: Context, text: String, lang: SpeakLang, slow: Boolean, key: String): Said {
        main.removeCallbacks(release)
        val engine = tts ?: start(context.applicationContext) ?: return Said.NoEngine
        val res = engine.setLanguage(lang.locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.i(TAG, "no voice for ${lang.tag} ($res)")
            main.postDelayed(release, IDLE_MS)
            return Said.Missing(lang)
        }
        engine.setSpeechRate(if (slow) 0.85f else 1f)
        speaking.value = key
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, key)
        Log.i(TAG, "speaking lang=${lang.tag} chars=${text.length}")
        return Said.Ok
    }

    fun stop() {
        tts?.stop()
        speaking.value = null
        main.removeCallbacks(release)
        main.postDelayed(release, IDLE_MS)
    }

    /** Opens the phone's screen for downloading voices (Tamil and Hindi often aren't there by default). */
    fun installIntent(): Intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private suspend fun start(app: Context): TextToSpeech? = suspendCancellableCoroutine { cont ->
        var engine: TextToSpeech? = null
        engine = TextToSpeech(app) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (!ok) { engine?.shutdown(); Log.w(TAG, "engine failed ($status)") }
            if (ok) {
                engine!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) = quiet(id)
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) = quiet(id)
                    override fun onStop(id: String?, interrupted: Boolean) = quiet(id)
                })
                tts = engine
            }
            if (cont.isActive) cont.resume(if (ok) engine else null)
        }
        cont.invokeOnCancellation { if (tts !== engine) engine?.shutdown() }
    }

    private fun quiet(id: String?) {
        main.post {
            if (speaking.value == id) speaking.value = null
            main.removeCallbacks(release)
            main.postDelayed(release, IDLE_MS)
        }
    }
}
