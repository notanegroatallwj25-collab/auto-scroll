package com.smartscroll.detection

import kotlin.math.abs

/**
 * Notices that a video started over from a steady stream of pictures, one every [STEP_MS].
 *
 * A restart shows the same frames again, so the last 2.5 seconds or more must match an earlier stretch
 * more closely than neighbouring pictures match each other, picture by picture. Differences are squared,
 * so that a person moving in front of an unchanged background still counts.
 */
class RestartDetector {
    private val pictures = ArrayList<IntArray>()
    /** differences[a][b] for b < a. */
    private val differences = ArrayList<FloatArray>()

    fun reset() {
        pictures.clear()
        differences.clear()
    }

    /** Returns the length of the video in milliseconds once it repeats, otherwise null. */
    fun add(frame: LumaFrame): Long? {
        if (pictures.size >= MAX_PICTURES) return null
        val picture = reduce(frame)
        differences += FloatArray(pictures.size) { difference(picture, pictures[it]) }
        pictures += picture
        val n = pictures.lastIndex
        if (n < MIN_LAG + LENGTHS.first()) return null

        val typical = (0..n - APART step 4).map { between(it + APART, it) }.sorted().let { it[it.size / 2] }
        if (typical < MIN_VARIETY) return null
        for (length in LENGTHS) {
            if (n < MIN_LAG + length) break
            // A still stretch matches itself, so the compared pictures must differ among themselves.
            if (!varies(n, length, maxOf(typical * 0.25f, 20f))) continue
            var step = 0f
            for (k in 0 until length) step += between(n - k, n - k - 1)
            val limit = step / length * CLOSENESS + NOISE
            val lag = (MIN_LAG..n - length + 1).map { it to match(n, length, it) }.minBy { it.second }
            if (lag.second < limit) return lag.first * STEP_MS
        }
        return null
    }

    /** Mean difference to the stretch [lag] pictures earlier, or infinity when single pictures do not fit. */
    private fun match(last: Int, length: Int, lag: Int): Float {
        var sum = 0f
        var misfits = 0
        for (i in last - length + 1..last) {
            val difference = between(i, i - lag)
            val neighbours = maxOf(between(i, i - 1), if (i < last) between(i + 1, i) else 0f)
            if (difference > neighbours + 2 * NOISE && ++misfits > MAX_MISFITS) return Float.POSITIVE_INFINITY
            sum += difference
        }
        return sum / length
    }

    private fun varies(last: Int, length: Int, minimum: Float): Boolean {
        for (a in last - length + 2..last) for (b in last - length + 1 until a) if (between(a, b) >= minimum) return true
        return false
    }

    private fun between(later: Int, earlier: Int) = differences[later][earlier]

    /** The middle of the screen at half resolution, slightly blurred; captions and buttons are left out. */
    private fun reduce(f: LumaFrame): IntArray {
        val rows = f.height * 15 / 100 until f.height * 65 / 100 step 2
        val columns = f.width / 10 until f.width * 78 / 100 step 2
        val out = IntArray(rows.count() * columns.count())
        var i = 0
        for (y in rows) for (x in columns) {
            var sum = 0
            var count = 0
            for (yy in maxOf(y - 1, 0)..minOf(y + 1, f.height - 1)) for (xx in maxOf(x - 1, 0)..minOf(x + 1, f.width - 1)) {
                val v = f.luma[yy * f.width + xx]
                if (v >= 0) { sum += v; count++ }
            }
            out[i++] = if (count == 0) -1 else sum * 16 / count // sixteenths keep small differences
        }
        return out
    }

    private fun difference(a: IntArray, b: IntArray): Float {
        if (a.size != b.size) return MISFIT
        var sum = 0L
        var count = 0
        for (i in a.indices) if (a[i] >= 0 && b[i] >= 0) {
            val d = a[i] - b[i]
            sum += d * d
            count++
        }
        return if (count == 0) MISFIT else sum / 256f / count
    }

    companion object {
        const val STEP_MS = 125L
        private const val MAX_PICTURES = 720 // 90 seconds
        private const val MIN_LAG = 24 // 3 seconds
        private const val APART = 16 // 2 seconds
        private const val MIN_VARIETY = 12f
        private const val CLOSENESS = 0.4f
        private const val NOISE = 0.3f
        private const val MAX_MISFITS = 2
        private const val MISFIT = 65_025f
        private val LENGTHS = intArrayOf(20, 28, 36)
    }
}
