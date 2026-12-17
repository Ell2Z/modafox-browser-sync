package org.modafox.browser.browser.qr

import android.os.Build
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDialogStatusBarEffect
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.modafox.browser.util.runQuietly

private class QrFrameAnalyzer(
    private val onQrDetected: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val reader = QRCodeReader()
    private val hints = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )
    private val handled = AtomicBoolean(false)
    private var buffer = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            if (handled.get()) return
            val plane = image.planes.firstOrNull() ?: return
            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0) return

            val needed = width * height
            if (buffer.size < needed) buffer = ByteArray(needed)

            val yBuffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            if (pixelStride == 1 && rowStride == width) {
                yBuffer.rewind()
                yBuffer.get(buffer, 0, needed)
            } else {
                var outIndex = 0
                for (row in 0 until height) {
                    val rowStart = row * rowStride
                    for (col in 0 until width) {
                        buffer[outIndex++] = yBuffer.get(rowStart + col * pixelStride)
                    }
                }
            }

            val source = PlanarYUVLuminanceSource(buffer, width, height, 0, 0, width, height, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = runCatching { reader.decode(bitmap, hints) }.getOrNull()
            reader.reset()

            val text = result?.text?.trim()?.takeIf { it.isNotEmpty() } ?: return
            if (handled.compareAndSet(false, true)) {
                onQrDetected(text)
            }
        } finally {
            image.close()
        }
    }
}

@Composable
internal fun QrScannerDialog(
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onResult: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hasFlash by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            val provider = runCatching { future.get() }.getOrNull()
            if (provider == null) {
                Toast.makeText(context, R.string.qr_scanner_unavailable, Toast.LENGTH_SHORT).show()
                onDismiss()
                return@Runnable
            }
            val preview = Preview.Builder().build().apply {
                surfaceProvider = previewView.surfaceProvider
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .apply {
                    setAnalyzer(executor, QrFrameAnalyzer { decoded ->
                        view.post {
                            val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                HapticFeedbackConstants.CONFIRM
                            } else {
                                HapticFeedbackConstants.LONG_PRESS
                            }
                            view.performHapticFeedback(feedback)
                            onResult(decoded)
                        }
                    })
                }
            runCatching {
                provider.unbindAll()
                val bound = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                camera = bound
                hasFlash = bound.cameraInfo.hasFlashUnit()
            }.onFailure {
                Toast.makeText(context, R.string.qr_scanner_unavailable, Toast.LENGTH_SHORT).show()
                onDismiss()
            }
        }
        future.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            runQuietly {
                if (future.isDone) future.get().unbindAll()
            }
            camera = null
            executor.shutdown()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            ViewfinderOverlay(modifier = Modifier.fillMaxSize())

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = Color.White
                        )
                    }
                    Text(
                        text = stringResource(R.string.qr_scanner_title),
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (hasFlash) {
                        IconButton(
                            onClick = {
                                val next = !torchOn
                                torchOn = next
                                camera?.cameraControl?.enableTorch(next)
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.52f))
                        ) {
                            Icon(
                                imageVector = if (torchOn) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
                                contentDescription = stringResource(
                                    if (torchOn) R.string.qr_scanner_torch_off else R.string.qr_scanner_torch_on
                                ),
                                tint = Color.White
                            )
                        }
                    } else {
                        Spacer(Modifier.size(44.dp))
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.qr_scanner_hint),
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
    ) {
        drawRect(color = Color.Black.copy(alpha = 0.54f))
        val boxSize = (minOf(size.width, size.height) * 0.64f).coerceIn(180.dp.toPx(), 300.dp.toPx())
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f
        val radius = 22.dp.toPx()

        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(radius, radius),
            blendMode = BlendMode.Clear
        )

        val stroke = 3.5.dp.toPx()
        val cornerLen = 28.dp.toPx()
        val right = left + boxSize
        val bottom = top + boxSize
        val bracketColor = Color.White

        // Top-left
        drawLine(bracketColor, Offset(left, top + cornerLen), Offset(left, top + radius / 2f), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(left + radius / 2f, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
        // Top-right
        drawLine(bracketColor, Offset(right - cornerLen, top), Offset(right - radius / 2f, top), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(right, top + radius / 2f), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(bracketColor, Offset(left, bottom - cornerLen), Offset(left, bottom - radius / 2f), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(left + radius / 2f, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(bracketColor, Offset(right - cornerLen, bottom), Offset(right - radius / 2f, bottom), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(right, bottom - radius / 2f), Offset(right, bottom - cornerLen), stroke, StrokeCap.Round)
    }
}
