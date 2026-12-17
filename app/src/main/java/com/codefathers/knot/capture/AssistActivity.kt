package com.codefathers.knot.capture

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codefathers.knot.capture.assist.ScreenRead
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.ui.theme.KnotTheme

/** The sheet that "Hold to Knot" opens over whatever app was on screen. */
class AssistActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val pkg = intent.getStringExtra(EXTRA_SOURCE)
        val screen = pending?.takeIf { it.sourcePackage == pkg }
        pending = null
        val capture = Capture(
            mode = CaptureMode.Screen,
            text = intent.getStringExtra(EXTRA_TEXT).orEmpty(),
            readOnly = true,
            sourcePackage = pkg,
            sourceLabel = pkg?.let(::appLabel),
            receivedAt = System.currentTimeMillis(),
            screen = screen,
        )
        setContent { KnotTheme { CaptureSheet(capture = capture, onClose = { finish() }) } }
    }

    private fun appLabel(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        const val EXTRA_TEXT = "knot.text"
        const val EXTRA_SOURCE = "knot.source"

        /** The structured screen read, handed over in-process (too big and too private for an intent). */
        @Volatile var pending: ScreenRead? = null
    }
}
