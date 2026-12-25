package com.smartscroll.detection

import kotlin.math.abs

/**
 * Notices that a short video started over, for apps that do not expose a playback position.
 *
 * With about one picture per second, single frames never match exactly. So the last few pictures are
 * compared, as a sequence, with every earlier stretch; a loop is a stretch that matches far better than
 * two moments of this video normally do. Nearly static videos give no answer, and a time limit applies.
 */
class LoopDetector {
    private class Shot(val at: Long, val frame: LumaFrame)

    private val shots = ArrayList<Shot>()

    /** Length of the detected clip and how closely it matched (0 = identical), for the log. */
    var evidence: String? = null
        private set

    fun reset() {
        shots.clear()
        evidence = null
    }

    /** Returns true once the video is seen repeating. */
    fun add(frame: LumaFrame, nowMs: Long): Boolean {
        if (shots.size >= MAX_SHOTS) return false
        shots += Shot(nowMs, frame)
        val n = shots.lastIndex
        if (n < SEQUENCE + 2) return false

        val normal = normalDifference()
        if (normal < MIN_VARIETY) return false
        for (j in SEQUENCE - 1 until n) {
            val lag = nowMs - shots[j].at
            if (lag < MIN_LENGTH_MS) break
            var sum = 0f
            var valid = true
            for (k in 0 until SEQUENCE) {
                val current = shots[n - k]
                val earlier = shots.minBy { abs(it.at - (current.at - lag)) }
                if (abs(earlier.at - (current.at - lag)) > MAX_OFFSET_MS) { valid = false; break }
                sum += difference(current.frame, earlier.frame)
            }
            val match = sum / SEQUENCE / normal
            if (valid && match < MATCH) {
                evidence = "clip=${lag}ms match=${(match * 100).toInt()}% variety=${normal.toInt()}"
                return true
            }
        }
        return false
    }

    /** Typical difference between two moments at least two seconds apart. */
    private fun normalDifference(): Float {
        val values = ArrayList<Float>()
        for (i in shots.indices step 2) {
            val other = shots.firstOrNull { it.at - shots[i].at >= 2_000 } ?: break
            values += difference(shots[i].frame, other.frame)
        }
        return if (values.isEmpty()) 0f else values.sorted()[values.size / 2]
    }

    /** Mean brightness difference in the middle of the screen, away from captions and buttons. */
    private fun difference(a: LumaFrame, b: LumaFrame): Float {
        if (a.luma.size != b.luma.size) return 255f
        var sum = 0
        var cells = 0
        for (y in a.height * 15 / 100 until a.height * 65 / 100) for (x in a.width / 10 until a.width * 78 / 100) {
            val i = y * a.width + x
            if (a.luma[i] >= 0 && b.luma[i] >= 0) {
                sum += abs(a.luma[i] - b.luma[i])
                cells++
            }
        }
        return if (cells == 0) 255f else sum.toFloat() / cells
    }

    private companion object {
        const val SEQUENCE = 4
        const val MAX_SHOTS = 90
        const val MIN_LENGTH_MS = 4_000L
        const val MAX_OFFSET_MS = 700L
        const val MIN_VARIETY = 6f
        const val MATCH = 0.4f
    }
}
