package com.smartscroll.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.smartscroll.platform.Bounds
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Swipes relative to the detected feed area, staying clear of system gesture edges. */
internal class GestureExecutor(private val service: AccessibilityService) {
    suspend fun swipeUp(feed: Bounds, durationMs: Long): Boolean {
        val x = feed.centerX.toFloat()
        return swipe(x, feed.top + feed.height * 0.72f, x, feed.top + feed.height * 0.22f, durationMs)
    }

    /** [forward] swipes towards the left, the "next photo" direction in left-to-right layouts. */
    suspend fun swipeSideways(feed: Bounds, forward: Boolean, durationMs: Long): Boolean {
        val y = feed.top + feed.height * 0.42f
        val right = feed.left + feed.width * 0.82f
        val left = feed.left + feed.width * 0.18f
        return if (forward) swipe(right, y, left, y, durationMs) else swipe(left, y, right, y, durationMs)
    }

    /** Taps the "next" side of a story, away from its header, reply box and most stickers. */
    suspend fun tapNextStory(width: Int, height: Int, mirrored: Boolean): Boolean {
        val x = width * if (mirrored) 0.08f else 0.92f
        return swipe(x, height * 0.45f, x, height * 0.45f + 1f, 50)
    }

    /** False when Android rejected the gesture or a real touch cancelled it. */
    private suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean =
        suspendCancellableCoroutine { cont ->
            val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
                .build()
            val callback = object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                override fun onCancelled(g: GestureDescription?) { if (cont.isActive) cont.resume(false) }
            }
            if (!service.dispatchGesture(gesture, callback, null) && cont.isActive) cont.resume(false)
        }
}
