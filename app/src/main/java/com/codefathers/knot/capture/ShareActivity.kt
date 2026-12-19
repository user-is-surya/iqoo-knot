package com.codefathers.knot.capture

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.codefathers.knot.capture.assist.ScreenRead
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.ui.sheet.PictureWaitSheet
import com.codefathers.knot.ui.theme.KnotTheme
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.ocr.PictureReader
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.codefathers.knot.understand.audio.VoiceNote

/**
 * "Share to Knot" and "Open with Knot": text, links, photos, screenshots and PDFs. Pictures are
 * read on the phone first, then go through the same sheet as everything else.
 */
class ShareActivity : ComponentActivity() {

    private var capture by mutableStateOf<Capture?>(null)
    private var failed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val pkg = referrer?.host?.takeIf { it != packageName }
        val label = pkg?.let(::appLabel)
        val uris = uris(intent)
        Gemma.warmUp(this, media = uris.isNotEmpty())
        val now = System.currentTimeMillis()

        if (uris.isEmpty()) {
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val text = listOfNotNull(subject?.takeIf { it.isNotBlank() && !body.contains(it) }, body).joinToString("\n")
            Log.i(ProcessTextActivity.TAG, "mode=Share from=$pkg len=${text.length}")
            // picked "Do" in the share sheet's direct-share row: open the Do sheet instead
            val viaDo = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID) == ShareTargets.DO ||
                intent.component?.className?.endsWith(".ShareDo") == true
            capture = Capture(if (viaDo) CaptureMode.Do else CaptureMode.Remember, text, true, pkg, label, now)
        } else {
            Log.i(ProcessTextActivity.TAG, "mode=Share from=$pkg files=${uris.size} type=${intent.type}")
            if (intent.type?.startsWith("audio/") == true) lifecycleScope.launch {
                // a voice note: decoded here, written down by Gemma, then read like any message
                val heard = withContext(Dispatchers.Default) {
                    VoiceNote.decode(this@ShareActivity, uris.first())?.let { Gemma.hear(this@ShareActivity, it.clips) }
                }
                Log.i(ProcessTextActivity.TAG, "voice note heard=${heard?.length}")
                if (heard.isNullOrBlank()) { failed = true; return@launch }
                capture = Capture(
                    CaptureMode.Remember, heard, true, pkg,
                    listOfNotNull(label, "voice note").joinToString(" · "), now,
                    // "this is Arjun, I'll pay you back" is Arjun talking, so it's owed to you
                    speaker = VoiceNote.speaker(heard),
                )
            } else lifecycleScope.launch {
                val p = PictureReader.read(this@ShareActivity, uris, intent.type)
                if (p == null || p.text.isBlank()) { failed = true; return@launch }
                val isPdf = p.how.startsWith("pdf")
                capture = Capture(
                    mode = CaptureMode.Remember,
                    text = p.text,
                    readOnly = true,
                    sourcePackage = pkg,
                    sourceLabel = listOfNotNull(label, if (isPdf) "PDF" else "picture").joinToString(" · "),
                    receivedAt = now,
                    screen = if (p.looksLikeChat) ScreenRead(p.text, pkg, p.pieces.size, p.pieces, p.width, p.height) else null,
                    attachments = if (isPdf) emptyList() else uris.take(1),
                )
            }
        }

        setContent {
            KnotTheme {
                val c = capture
                if (c != null) CaptureSheet(capture = c, onClose = { finish() })
                else PictureWaitSheet(failed = failed, onClose = { finish() }, voice = intent.type?.startsWith("audio/") == true)
            }
        }
    }

    private fun uris(i: Intent): List<Uri> = when (i.action) {
        Intent.ACTION_VIEW -> listOfNotNull(i.data)
        Intent.ACTION_SEND -> listOfNotNull(
            if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM),
        ).takeIf { i.type?.startsWith("text/") != true }.orEmpty()
        Intent.ACTION_SEND_MULTIPLE ->
            (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
        else -> emptyList()
    }

    private fun appLabel(pkg: String): String? = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
