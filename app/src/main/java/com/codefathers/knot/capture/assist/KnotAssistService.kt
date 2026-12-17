package com.codefathers.knot.capture.assist

import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.text.InputType
import android.util.Log
import com.codefathers.knot.capture.AssistActivity
import com.codefathers.knot.understand.llm.Gemma

/** Lets Knot be picked as the digital assistant ("Hold to Knot"). */
class KnotAssistService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        active = this
    }

    override fun onShutdown() {
        if (active === this) active = null
        super.onShutdown()
    }

    companion object {
        @Volatile var active: KnotAssistService? = null

        /**
         * Samsung's side key and gesture open the assistant without asking for the
         * screen. The assistant may ask again itself, this time with the screen.
         */
        fun reshowWithScreen(): Boolean {
            val service = active ?: return false
            android.util.Log.i(KnotSession.TAG, "disabledShowContext=${service.disabledShowContext}")
            val args = Bundle().apply { putBoolean(KnotSession.ARG_RESHOWN, true) }
            service.showSession(
                args,
                VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT,
            )
            return true
        }
    }
}

class KnotSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = KnotSession(this)
}

/**
 * One "Hold to Knot". Android hands us the text on screen; we pull out the readable
 * text and open the Knot sheet over the app.
 */
class KnotSession(context: Context) : VoiceInteractionSession(context) {

    private var waitingForReshow = false
    private var handled = false

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val withAssist = showFlags and SHOW_WITH_ASSIST != 0
        val reshown = args?.getBoolean(ARG_RESHOWN) == true
        Log.i(TAG, "onShow flags=$showFlags withAssist=$withAssist reshown=$reshown")
        handled = false
        // start loading Gemma now: the side key press is the earliest moment we know
        Gemma.warmUp(context)

        // 1. Knot's own screen reader, if the user turned it on (works on One UI 9)
        val read = KnotReaderService.active?.readTopApp()
        if (read != null) {
            Log.i(TAG, "reader from=${read.sourcePackage} nodes=${read.nodes} len=${read.text.length}")
            handled = true
            AssistActivity.pending = read
            openSheet(read.text, read.sourcePackage)
            return
        }

        // 2. the standard assistant route, for phones that hand the screen to us
        if (!withAssist && !reshown) {
            waitingForReshow = KnotAssistService.reshowWithScreen()
            Log.i(TAG, "asked again with the screen: $waitingForReshow")
        } else {
            waitingForReshow = false
        }
    }

    override fun onHandleAssist(state: AssistState) {
        val structure = state.assistStructure
        Log.i(TAG, "onHandleAssist index=${state.index} count=${state.count} structure=${structure != null} " +
            "content=${state.assistContent != null}")
        if (handled) return // the reader already got it
        if (waitingForReshow) return // the second show brings the screen
        if (state.index != 0) return // only the top activity
        if (structure == null) {
            Log.w(TAG, "no assist structure (screen reading off, or the app blocked it)")
            openSheet(text = "", sourcePackage = null)
            return
        }

        val lines = ArrayList<String>()
        var nodes = 0
        for (i in 0 until structure.windowNodeCount) {
            walk(structure.getWindowNodeAt(i).rootViewNode, lines) { nodes++ }
        }
        val text = lines.joinToString("\n").take(MAX_CHARS)
        val pkg = structure.activityComponent?.packageName

        Log.i(TAG, "assist from=$pkg windows=${structure.windowNodeCount} nodes=$nodes lines=${lines.size} len=${text.length}")
        openSheet(text, pkg)
    }

    override fun onHandleScreenshot(screenshot: android.graphics.Bitmap?) {
        Log.i(TAG, "screenshot=${screenshot?.let { "${it.width}x${it.height}" } ?: "none"}")
    }

    private fun walk(node: AssistStructure.ViewNode?, out: MutableList<String>, onNode: () -> Unit) {
        if (node == null) return
        onNode()
        if (!isPassword(node)) {
            val t = node.text?.toString()?.trim()
            if (!t.isNullOrEmpty() && (out.isEmpty() || out.last() != t)) out += t
        }
        for (i in 0 until node.childCount) walk(node.getChildAt(i), out, onNode)
    }

    // never read password fields
    private fun isPassword(node: AssistStructure.ViewNode): Boolean {
        val type = node.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        // variation numbers overlap between classes, so check the class first
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun openSheet(text: String, sourcePackage: String?) {
        val intent = Intent(context, AssistActivity::class.java)
            .putExtra(AssistActivity.EXTRA_TEXT, text)
            .putExtra(AssistActivity.EXTRA_SOURCE, sourcePackage)
        try {
            startAssistantActivity(intent)
        } catch (e: IllegalStateException) {
            // the session was already hidden (e.g. a second callback arrived late): open it as a normal screen
            Log.w(TAG, "session hidden, opening sheet directly")
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        hide()
    }

    companion object {
        const val TAG = "Knot.Assist"
        const val ARG_RESHOWN = "knot.reshown"
        const val MAX_CHARS = 20_000
    }
}

/** Android requires an assistant to come with a recognizer. Knot's real voice capture comes later. */
class KnotRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }
    override fun onCancel(listener: Callback?) = Unit
    override fun onStopListening(listener: Callback?) = Unit
}
