package com.codefathers.knot.capture.camera

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.codefathers.knot.capture.Capture
import com.codefathers.knot.capture.CaptureMode
import com.codefathers.knot.capture.assist.ScreenRead
import com.codefathers.knot.ui.sheet.CaptureSheet
import com.codefathers.knot.ui.sheet.PictureWaitSheet
import com.codefathers.knot.ui.theme.KnotColors
import com.codefathers.knot.ui.theme.KnotTheme
import com.codefathers.knot.understand.llm.Gemma
import com.codefathers.knot.understand.ocr.PictureReader
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors

/**
 * Knot's camera: point at a bill, poster or notice board and take a picture (read on the phone),
 * or at a QR code (Wi-Fi, UPI, event, contact, link) and Knot reads it live. The camera stops
 * the moment this screen goes away; QR scanning runs on small frames to keep the phone cool.
 */
class CameraActivity : ComponentActivity() {

    private var capture by mutableStateOf<Capture?>(null)
    private var reading by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var qr by mutableStateOf<QrText.Read?>(null)
    private val analysis = Executors.newSingleThreadExecutor()
    private var imageCapture: ImageCapture? = null
    private val scanner by lazy {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Gemma.warmUp(this, media = true)
        setContent {
            KnotTheme {
                val c = capture
                when {
                    c != null -> CaptureSheet(capture = c, onClose = { finish() })
                    reading || failed -> PictureWaitSheet(failed = failed, onClose = { finish() })
                    else -> CameraScreen()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        analysis.shutdown()
        scanner.close()
    }

    @Composable
    private fun CameraScreen() {
        var allowed by androidx.compose.runtime.remember {
            mutableStateOf(ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; if (!it) finish() }
        LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
        val owner = LocalLifecycleOwner.current

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (allowed) AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).also { view ->
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            val provider = future.get()
                            val small = ResolutionSelector.Builder()
                                .setResolutionStrategy(ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                                .build()
                            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                            val scan = ImageAnalysis.Builder()
                                .setResolutionSelector(small)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also { it.setAnalyzer(analysis, ::analyze) }
                            val shot = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                            imageCapture = shot
                            runCatching {
                                provider.unbindAll()
                                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, scan, shot)
                            }.onFailure { Log.w(TAG, "camera bind failed: ${it.javaClass.simpleName}") }
                        }, ContextCompat.getMainExecutor(ctx))
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { finish() }) { Text("Close", color = Color.White) }
                    Text("Point at a bill, poster or QR code", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                    qr?.let { found ->
                        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("QR code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(found.headline, style = MaterialTheme.typography.titleMedium)
                                }
                                Button(onClick = { openQr(found) }, shape = RoundedCornerShape(14.dp)) { Text("Knot it") }
                            }
                        }
                    }
                    // shutter: a ring in the brand red
                    Box(
                        Modifier.size(78.dp).border(4.dp, Color.White, CircleShape).padding(8.dp)
                            .background(KnotColors.Red, CircleShape).clickable { takePicture() },
                    )
                }
            }
        }
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun analyze(proxy: androidx.camera.core.ImageProxy) {
        val media = proxy.image
        if (media == null || qr != null) { proxy.close(); return } // one QR at a time; stop scanning once found
        scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
            .addOnSuccessListener { codes ->
                codes.firstOrNull { !it.rawValue.isNullOrBlank() }?.let { code ->
                    val read = QrText.describe(code.rawValue!!)
                    Log.i(TAG, "qr kind=${read.kind}")
                    runOnUiThread { if (qr == null) qr = read }
                }
            }
            .addOnCompleteListener { proxy.close() }
    }

    private fun openQr(read: QrText.Read) {
        capture = Capture(CaptureMode.Remember, read.text, true, null, "QR code", System.currentTimeMillis())
    }

    private fun takePicture() {
        val shot = imageCapture ?: return
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "knot-${System.currentTimeMillis()}.jpg")
        reading = true
        shot.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    Log.i(TAG, "photo taken ${file.length() / 1000} KB")
                    read(Uri.fromFile(file))
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.w(TAG, "photo failed: ${exception.imageCaptureError}")
                    failed = true
                }
            },
        )
    }

    private fun read(uri: Uri) = lifecycleScope.launch {
        val p = PictureReader.read(this@CameraActivity, listOf(uri), "image/jpeg")
        if (p == null || p.text.isBlank()) { failed = true; return@launch }
        capture = Capture(
            mode = CaptureMode.Remember,
            text = p.text,
            readOnly = true,
            sourcePackage = null,
            sourceLabel = "camera",
            receivedAt = System.currentTimeMillis(),
            screen = if (p.looksLikeChat) ScreenRead(p.text, null, p.pieces.size, p.pieces, p.width, p.height) else null,
            attachments = listOf(uri),
        )
    }

    companion object {
        private const val TAG = "Knot.Camera"
    }
}
