package com.codefathers.knot.capture

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codefathers.knot.capture.assist.ScreenRead
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.ui.theme.KnotTheme

enum class CaptureMode { Remember, Do, Screen }

/** What arrived from another app when the user picked Remember or Do. */
data class Capture(
    val mode: CaptureMode,
    val text: String,
    val readOnly: Boolean,
    val sourcePackage: String?,
    val sourceLabel: String?,
    val receivedAt: Long,
    /** Hold to Knot: what was on screen, with positions, so we can tell who said what. */
    val screen: ScreenRead? = null,
    /** Shared pictures, kept with the knot (a ticket for the Day-of pass). */
    val attachments: List<android.net.Uri> = emptyList(),
    /** Who is talking, when we know (a voice note that starts "this is Arjun"). */
    val speaker: String? = null,
)

/**
 * Entry point for the system text selection menu (ACTION_PROCESS_TEXT).
 * Opens as a see-through sheet over the app the user was in.
 */
abstract class ProcessTextActivity : ComponentActivity() {

    abstract val mode: CaptureMode

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        Gemma.warmUp(this)
        val capture = readCapture(intent)
        // never log the text itself, only its shape
        Log.i(TAG, "mode=${capture.mode} from=${capture.sourcePackage} len=${capture.text.length} readOnly=${capture.readOnly}")

        setContent {
            KnotTheme {
                CaptureSheet(capture = capture, onClose = { finish() })
            }
        }
    }

    private fun readCapture(intent: Intent): Capture {
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        val readOnly = intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        // callingPackage is set because the menu starts us for a result; referrer is the backup
        val pkg = callingPackage ?: intent.getStringExtra(EXTRA_SOURCE) ?: referrer?.host
        return Capture(
            mode = mode,
            text = text,
            readOnly = readOnly,
            sourcePackage = pkg,
            sourceLabel = pkg?.let(::appLabel),
            receivedAt = System.currentTimeMillis(),
        )
    }

    private fun appLabel(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        const val TAG = "Knot.Capture"
        /** The app a message came from, when Knot opens the sheet itself (a noticed promise). */
        const val EXTRA_SOURCE = "knot.source_pkg"
    }
}

class RememberActivity : ProcessTextActivity() {
    override val mode = CaptureMode.Remember
}

class DoActivity : ProcessTextActivity() {
    override val mode = CaptureMode.Do
}
