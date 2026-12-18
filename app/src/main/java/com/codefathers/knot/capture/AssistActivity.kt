package com.codefathers.knot.capture

import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.codefathers.knot.capture.assist.KnotReaderService
import com.codefathers.knot.capture.assist.ScreenRead
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.ui.theme.KnotTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The sheet that "Hold to Knot" (side key or Quick Settings tile) opens over whatever app was on screen. */
class AssistActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (intent.getBooleanExtra(EXTRA_READ_LATER, false) && savedInstanceState == null) {
            // from the tile: wait for the shade to slide away, then read the app underneath
            lifecycleScope.launch {
                val t0 = SystemClock.elapsedRealtime()
                var read: ScreenRead? = null
                if (KnotReaderService.active != null) {
                    while (read == null && SystemClock.elapsedRealtime() - t0 < 1500) {
                        delay(80)
                        read = KnotReaderService.active?.readTopApp()
                    }
                }
                Log.i(TAG, "tile read from=${read?.sourcePackage} len=${read?.text?.length} after=${SystemClock.elapsedRealtime() - t0} ms")
                show(read?.text.orEmpty(), read?.sourcePackage, read)
            }
            return
        }
        val pkg = intent.getStringExtra(EXTRA_SOURCE)
        val screen = pending?.takeIf { it.sourcePackage == pkg }
        pending = null
        show(intent.getStringExtra(EXTRA_TEXT).orEmpty(), pkg, screen)
    }

    private fun show(text: String, pkg: String?, screen: ScreenRead?) {
        val capture = Capture(
            mode = CaptureMode.Screen,
            text = text,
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
        private const val TAG = "Knot.Assist"
        const val EXTRA_TEXT = "knot.text"
        const val EXTRA_SOURCE = "knot.source"
        /** Opened from the Quick Settings tile: read the screen once the shade is gone. */
        const val EXTRA_READ_LATER = "knot.read_later"

        /** The structured screen read, handed over in-process (too big and too private for an intent). */
        @Volatile var pending: ScreenRead? = null
    }
}
