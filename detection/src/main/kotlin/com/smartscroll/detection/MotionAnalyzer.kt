package com.smartscroll.detection

import com.smartscroll.platform.Bounds
import kotlin.math.abs

/** A tiny greyscale thumbnail of the screen. Values are 0..255; masked cells are -1. */
class LumaFrame(val width: Int, val height: Int, val luma: IntArray) {
    init { require(luma.size == width * height) }

    /** Hides a screen area, such as SmartScroll's own floating control. */
    fun mask(area: Bounds, screenWidth: Int, screenHeight: Int): LumaFrame {
        val copy = luma.copyOf()
        for (y in 0 until height) for (x in 0 until width) {
            val left = x * screenWidth / width
            val top = y * screenHeight / height
            val right = (x + 1) * screenWidth / width
            val bottom = (y + 1) * screenHeight / height
            if (left < area.right && right > area.left && top < area.bottom && bottom > area.top) copy[y * width + x] = -1
        }
        return LumaFrame(width, height, copy)
    }
}

/**
 * @property movement share of recent frame pairs that moved, 0..1
 * @property sceneChanges number of near-total picture changes since the last reset
 */
data class VisualEvidence(
    val intervals: Int,
    val spanMs: Long,
    val movement: Float,
    val sceneChanges: Int,
    val isBlank: Boolean,
)

/**
 * Tells moving pictures from still ones. Only the middle of the screen is compared, because captions,
 * the scrolling sound title and the spinning disc also move on photo posts.
 */
class MotionAnalyzer {
    private val changed = ArrayDeque<Boolean>()
    private var last: LumaFrame? = null
    private var firstAt = 0L
    private var sceneChanges = 0

    fun reset() {
        changed.clear()
        last = null
        sceneChanges = 0
    }

    fun add(frame: LumaFrame, nowMs: Long): VisualEvidence {
        val previous = last
        last = frame
        if (previous == null || previous.luma.size != frame.luma.size) {
            changed.clear()
            firstAt = nowMs
            return evidence(frame, nowMs)
        }
        val difference = changedShare(previous, frame)
        changed.addLast(difference > MOVING_SHARE)
        if (changed.size > WINDOW) changed.removeFirst()
        if (difference > SCENE_SHARE) sceneChanges++
        return evidence(frame, nowMs)
    }

    private fun evidence(frame: LumaFrame, now: Long) = VisualEvidence(
        intervals = changed.size,
        spanMs = now - firstAt,
        movement = if (changed.isEmpty()) 0f else changed.count { it }.toFloat() / changed.size,
        sceneChanges = sceneChanges,
        isBlank = isBlank(frame),
    )

    private inline fun forCentre(f: LumaFrame, block: (Int) -> Unit) {
        for (y in f.height * 15 / 100 until f.height * 65 / 100)
            for (x in f.width * 10 / 100 until f.width * 78 / 100) block(y * f.width + x)
    }

    private fun changedShare(a: LumaFrame, b: LumaFrame): Float {
        var cells = 0
        var moved = 0
        forCentre(a) { i ->
            if (a.luma[i] >= 0 && b.luma[i] >= 0) {
                cells++
                if (abs(a.luma[i] - b.luma[i]) > CELL_DELTA) moved++
            }
        }
        return if (cells == 0) 0f else moved.toFloat() / cells
    }

    private fun isBlank(f: LumaFrame): Boolean {
        var min = 255
        var max = 0
        forCentre(f) { i ->
            val v = f.luma[i]
            if (v >= 0) { min = minOf(min, v); max = maxOf(max, v) }
        }
        return max - min <= 6
    }

    private companion object {
        const val WINDOW = 8
        const val CELL_DELTA = 6
        const val MOVING_SHARE = 0.015f
        const val SCENE_SHARE = 0.45f
    }
}
