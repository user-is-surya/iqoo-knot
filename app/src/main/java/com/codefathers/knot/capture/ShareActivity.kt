package com.codefathers.knot.capture

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.ui.theme.KnotTheme

/** "Share to Knot" for text and links. Images, PDFs and voice notes come through here too, later. */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Gemma.warmUp(this)

        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val text = listOfNotNull(subject?.takeIf { it.isNotBlank() && !body.contains(it) }, body).joinToString("\n")
        val pkg = referrer?.host?.takeIf { it != packageName }
        Log.i(ProcessTextActivity.TAG, "mode=Share from=$pkg len=${text.length}")

        val capture = Capture(
            mode = CaptureMode.Remember,
            text = text,
            readOnly = true,
            sourcePackage = pkg,
            sourceLabel = pkg?.let(::appLabel),
            receivedAt = System.currentTimeMillis(),
        )
        setContent { KnotTheme { CaptureSheet(capture = capture, onClose = { finish() }) } }
    }

    private fun appLabel(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
