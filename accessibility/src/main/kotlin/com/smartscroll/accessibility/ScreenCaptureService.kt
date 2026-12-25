package com.smartscroll.accessibility

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.core.content.IntentCompat
import com.smartscroll.detection.LumaFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The newest tiny greyscale picture of the screen, or null while smooth capture is off. */
internal object ScreenFrames {
    @Volatile var latest: LumaFrame? = null
}

/**
 * Optional smooth screen capture, used only to notice that a video started over. Android asks the user
 * every time. Only the newest thumbnail is kept, in memory; it ends together with the automation.
 */
class ScreenCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            showNotification()
            val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
            if (data == null || projection != null) {
                if (projection == null) stopSelf()
                return START_NOT_STICKY
            }
            begin(intent.getIntExtra(EXTRA_CODE, 0), data)
        } catch (e: Exception) {
            // Without it SmartScroll still works, only less exactly.
            Log.w(TAG, "Smooth capture unavailable", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(code: Int, data: Intent) {
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data) ?: return stopSelf()
        projection = p
        val worker = HandlerThread("capture").also { it.start(); thread = it }
        val handler = Handler(worker.looper)
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, handler)

        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        val width = CAPTURE_WIDTH
        val height = (CAPTURE_WIDTH.toLong() * metrics.heightPixels / metrics.widthPixels).toInt().coerceAtLeast(GRID_H)
        val r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).also { reader = it }
        r.setOnImageAvailableListener({ source ->
            runCatching {
                source.acquireLatestImage()?.use { image ->
                    val now = SystemClock.uptimeMillis()
                    if (now - lastAt >= MIN_INTERVAL_MS && AutomationController.runState.value == RunState.RUNNING) {
                        lastAt = now
                        ScreenFrames.latest = toLuma(image)
                    }
                }
            }
        }, handler)
        display = p.createVirtualDisplay(
            "SmartScroll", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
        )
        Log.i(TAG, "Smooth capture on ${width}x$height")
        scope.launch {
            AutomationController.runState.first { it == RunState.STOPPED }
            stopSelf()
        }
    }

    /** Averages every pixel into a coarse brightness grid. */
    private fun toLuma(image: Image): LumaFrame {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val sums = IntArray(GRID_W * GRID_H)
        val counts = IntArray(GRID_W * GRID_H)
        for (y in 0 until image.height) {
            val row = y * GRID_H / image.height * GRID_W
            for (x in 0 until image.width) {
                val at = y * plane.rowStride + x * plane.pixelStride
                val luma = (buffer.get(at).toInt() and 0xFF) * 77 + (buffer.get(at + 1).toInt() and 0xFF) * 150 + (buffer.get(at + 2).toInt() and 0xFF) * 29
                val cell = row + x * GRID_W / image.width
                sums[cell] += luma shr 8
                counts[cell]++
            }
        }
        return LumaFrame(GRID_W, GRID_H, IntArray(sums.size) { if (counts[it] == 0) -1 else sums[it] / counts[it] })
    }

    private fun showNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.capture_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_overlay_play)
            .setContentTitle(getString(R.string.capture_title))
            .setContentText(getString(R.string.capture_text))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(ID, notification)
        }
    }

    override fun onDestroy() {
        ScreenFrames.latest = null
        scope.cancel()
        display?.release()
        reader?.setOnImageAvailableListener(null, null)
        runCatching { projection?.stop() }
        thread?.quitSafely()
        reader?.close()
        ScreenFrames.latest = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SmartScroll"
        private const val CHANNEL = "capture"
        private const val ID = 1
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CAPTURE_WIDTH = 96
        private const val GRID_W = 48
        private const val GRID_H = 96
        private const val MIN_INTERVAL_MS = 30L

        /** Call with the user's answer to Android's capture question, after the automation was started. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            context.startForegroundService(
                Intent(context, ScreenCaptureService::class.java).putExtra(EXTRA_CODE, resultCode).putExtra(EXTRA_DATA, data),
            )
        }
    }
}
