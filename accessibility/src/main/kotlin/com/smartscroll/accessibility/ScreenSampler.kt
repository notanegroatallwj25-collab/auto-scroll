package com.smartscroll.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.smartscroll.detection.LumaFrame
import com.smartscroll.detection.OcrLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Takes in-memory screenshots (Android 11+). They are reduced or read on the device, then recycled. */
internal class ScreenSampler(private val service: AccessibilityService) {
    private val recognizerLazy = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    val isSupported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Null when unsupported, throttled by the system or blocked by a secure window. */
    suspend fun capture(): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) captureR() else null

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureR(): Bitmap? = suspendCancellableCoroutine { cont ->
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY,
            Dispatchers.Default.asExecutor(),
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val bitmap = runCatching {
                        result.hardwareBuffer.use { buffer ->
                            val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                            hardware?.copy(Bitmap.Config.ARGB_8888, false).also { hardware?.recycle() }
                        }
                    }.getOrNull()
                    if (cont.isActive) cont.resume(bitmap) else bitmap?.recycle()
                }

                override fun onFailure(errorCode: Int) {
                    if (cont.isActive) cont.resume(null)
                }
            },
        )
    }

    fun toLuma(bitmap: Bitmap): LumaFrame {
        val small = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, true)
        val pixels = IntArray(GRID_W * GRID_H)
        small.getPixels(pixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        if (small !== bitmap) small.recycle()
        for (i in pixels.indices) {
            val p = pixels[i]
            pixels[i] = ((p shr 16 and 0xFF) * 77 + (p shr 8 and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
        }
        return LumaFrame(GRID_W, GRID_H, pixels)
    }

    /** On-device OCR with the bundled Latin model. */
    suspend fun readText(bitmap: Bitmap): List<OcrLine> = suspendCancellableCoroutine { cont ->
        recognizerLazy.value.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                    line.boundingBox?.let { OcrLine(line.text, it.exactCenterY() / bitmap.height) }
                }
                if (cont.isActive) cont.resume(lines)
            }
            .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
            .addOnCanceledListener { if (cont.isActive) cont.resume(emptyList()) }
    }

    fun close() {
        if (recognizerLazy.isInitialized()) recognizerLazy.value.close()
    }

    private companion object {
        const val GRID_W = 48
        const val GRID_H = 96
    }
}
