package com.codefathers.knot.understand.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.codefathers.knot.understand.ChatLayout
import com.codefathers.knot.understand.ScreenNode
import com.codefathers.knot.understand.llm.Gemma
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Text read from a picture or a PDF, with where each line sat, so chat screenshots keep who said what. */
data class Picture(
    val text: String,
    val pieces: List<ScreenNode>,
    val width: Int,
    val height: Int,
    val looksLikeChat: Boolean,
    /** How it was read: "pdf text", "ocr latin", "ocr devanagari", "gemma vision". */
    val how: String,
    val millis: Long,
)

/**
 * Reads pictures and PDFs on the phone. ML Kit first (fast, Latin and Devanagari); when that
 * finds next to nothing, say a Tamil poster, Gemma's vision reads it instead.
 */
object PictureReader {
    private const val TAG = "Knot.Ocr"
    private const val MAX_SIDE = 2000
    private const val MAX_PDF_PAGES = 6

    suspend fun read(context: Context, uris: List<Uri>, mime: String?, allowVision: Boolean = true): Picture? = withContext(Dispatchers.Default) {
        val t0 = SystemClock.elapsedRealtime()
        val parts = uris.take(4).mapNotNull { uri ->
            val type = mime?.takeIf { it != "*/*" } ?: context.contentResolver.getType(uri)
            runCatching { if (type == "application/pdf") pdf(context, uri) else image(context, uri, allowVision) }
                .onFailure { Log.w(TAG, "could not read: ${it.javaClass.simpleName}") }
                .getOrNull()
        }
        if (parts.isEmpty()) return@withContext null
        val p = if (parts.size == 1) parts[0] else Picture(
            text = parts.joinToString("\n\n") { it.text },
            pieces = emptyList(), width = 0, height = 0, looksLikeChat = false,
            how = parts.map { it.how }.distinct().joinToString(" + "), millis = 0,
        )
        val ms = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "read parts=${parts.size} how=${p.how} chars=${p.text.length} lines=${p.pieces.size} chat=${p.looksLikeChat} ms=$ms")
        p.copy(millis = ms)
    }

    private suspend fun image(context: Context, uri: Uri, allowVision: Boolean): Picture? {
        val bmp = decode(context, uri) ?: return null
        val ocr = ocr(bmp)
        if (ocr != null && letters(ocr.text) >= 15 || !allowVision) return ocr
        // ML Kit can't read Tamil, Telugu, Malayalam, Kannada or Bengali script: let Gemma look
        val seen = Gemma.transcribe(context, jpeg(bmp))
        return if (!seen.isNullOrBlank() && letters(seen) > letters(ocr?.text.orEmpty())) {
            Picture(seen.trim(), emptyList(), bmp.width, bmp.height, false, "gemma vision", 0)
        } else ocr
    }

    private suspend fun pdf(context: Context, uri: Uri): Picture? {
        val fd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return fd.use {
            PdfRenderer(it).use { r ->
                val pages = minOf(r.pageCount, MAX_PDF_PAGES)
                // The text layer first: exact, and no OCR needed
                if (Build.VERSION.SDK_INT >= 35) {
                    val text = runCatching {
                        (0 until pages).joinToString("\n") { i ->
                            r.openPage(i).use { page -> page.textContents.joinToString("\n") { c -> c.text } }
                        }
                    }.getOrNull().orEmpty()
                    if (letters(text) >= 30) return Picture(text.trim(), emptyList(), 0, 0, false, "pdf text", 0)
                }
                // A scanned PDF: render the pages and read them like photos
                val texts = (0 until minOf(pages, 3)).mapNotNull { i ->
                    r.openPage(i).use { page ->
                        val scale = (MAX_SIDE.toFloat() / maxOf(page.width, page.height)).coerceAtMost(3f)
                        val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }.let { ocr(it)?.text }
                }
                Picture(texts.joinToString("\n\n").trim(), emptyList(), 0, 0, false, "pdf ocr", 0)
            }
        }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = maxOf(info.size.width, info.size.height)
            if (big > MAX_SIDE) {
                val s = MAX_SIDE.toFloat() / big
                d.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
            }
        }
    }.getOrNull()

    /** Runs the Latin and Devanagari readers side by side and keeps the more confident reading. */
    private suspend fun ocr(bmp: Bitmap): Picture? = coroutineScope {
        val img = InputImage.fromBitmap(bmp, 0)
        val latin = async { runCatching { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { it.process(img).await() } }.getOrNull() }
        val deva = async { runCatching { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()).use { it.process(img).await() } }.getOrNull() }
        val a = latin.await(); val b = deva.await()
        val (best, how) = listOfNotNull(a?.let { it to "ocr latin" }, b?.let { it to "ocr devanagari" })
            .maxByOrNull { score(it.first) } ?: return@coroutineScope null
        val lines = best.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            val box = l.boundingBox ?: return@mapNotNull null
            ScreenNode(l.text, null, box.left, box.top, box.right, box.bottom)
        }.sortedWith(compareBy({ it.top }, { it.left }))
        Picture(
            text = rows(lines),
            pieces = lines, width = bmp.width, height = bmp.height,
            looksLikeChat = looksLikeChat(lines, bmp.width), how = how, millis = 0,
        )
    }

    private fun score(t: Text): Double =
        t.textBlocks.flatMap { it.lines }.sumOf { l -> l.text.count(Char::isLetterOrDigit) * l.confidence.toDouble().coerceIn(0.0, 1.0) }

    /**
     * Lines that sit side by side (a ticket's "Date | Time | Screen") go on one row, left to right,
     * so a two-column layout doesn't read as a zigzag.
     */
    fun rows(lines: List<ScreenNode>): String {
        val out = ArrayList<MutableList<ScreenNode>>()
        for (n in lines.sortedBy { (it.top + it.bottom) / 2 }) {
            val mid = (n.top + n.bottom) / 2
            val h = (n.bottom - n.top).coerceAtLeast(1)
            val row = out.lastOrNull()?.takeIf { r -> r.any { kotlin.math.abs((it.top + it.bottom) / 2 - mid) < minOf(h, it.bottom - it.top).coerceAtLeast(1) * 0.6 } }
            if (row != null) row += n else out += mutableListOf(n)
        }
        return out.joinToString("\n") { r -> r.sortedBy { it.left }.joinToString("  |  ") { it.text.trim() } }
    }

    /** Bubbles on both sides and a few time stamps: a chat screenshot. */
    fun looksLikeChat(lines: List<ScreenNode>, width: Int): Boolean {
        if (width <= 0 || lines.size < 4) return false
        val left = lines.count { it.left < width * 0.2 && it.right < width * 0.8 }
        val right = lines.count { it.left > width * 0.25 && it.right > width * 0.8 }
        val stamps = lines.count { ChatLayout.timeOnly(it.text) != null }
        return left >= 1 && right >= 1 && stamps >= 2
    }

    private fun letters(s: String) = s.count(Char::isLetter)

    private fun jpeg(bmp: Bitmap): ByteArray {
        val s = (1024f / maxOf(bmp.width, bmp.height)).coerceAtMost(1f)
        val small = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
        return ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }
}
