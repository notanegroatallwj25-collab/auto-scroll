package com.smartscroll.detection

/**
 * Picks the playback position that is really moving. Apps keep unused or hidden bars in the screen
 * whose value never changes; those must not be mistaken for the video, nor for a paused video.
 */
class LiveProgress {
    private class Bar(var value: Float) {
        var changedAt: Long? = null
    }

    private val bars = HashMap<String, Bar>()

    fun reset() = bars.clear()

    /** Returns null until a bar has moved, and again once it stops for longer than [STALE_MS]. */
    fun filter(positions: Map<String, Float>, nowMs: Long): Float? {
        for ((name, value) in positions) {
            val bar = bars[name]
            if (bar == null) {
                bars[name] = Bar(value)
            } else if (bar.value != value) {
                bar.value = value
                bar.changedAt = nowMs
            }
        }
        return bars.filterKeys { it in positions }.values
            .filter { bar -> bar.changedAt?.let { nowMs - it < STALE_MS } == true }
            .maxByOrNull { it.changedAt!! }?.value
    }

    private companion object {
        /** YouTube speaks whole seconds, so allow a little more than one. */
        const val STALE_MS = 2_200L
    }
}
