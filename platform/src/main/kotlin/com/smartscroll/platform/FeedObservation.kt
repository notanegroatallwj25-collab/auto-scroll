package com.smartscroll.platform

import kotlin.math.roundToInt

enum class SignalKind { AD, CAROUSEL, PHOTO, VIDEO, LOADING }

/**
 * One independent piece of evidence.
 * [weight] is how strongly it alone implies [kind] (0..1). [reason] must never contain post content.
 */
data class Signal(val kind: SignalKind, val weight: Double, val reason: String)

/** Noisy-OR fusion: independent clues reinforce each other but never exceed 100. */
fun Iterable<Signal>.confidence(kind: SignalKind): Int {
    val miss = filter { it.kind == kind }.fold(1.0) { acc, s -> acc * (1.0 - s.weight.coerceIn(0.0, 1.0)) }
    return ((1.0 - miss) * 100).roundToInt()
}

data class PageInfo(val current: Int, val total: Int) {
    val isLast get() = current >= total
}

/** What a platform adapter understood from a [ScreenSnapshot]. */
data class FeedObservation(
    val platform: Platform,
    /** True only when the vertical short-video feed itself is on screen. */
    val isFeed: Boolean,
    /** A comment sheet, text field or similar is open: never scroll. */
    val isBlocked: Boolean = false,
    /** Why it is blocked, for the log. Never contains screen content. */
    val blockReason: String? = null,
    val feedBounds: Bounds? = null,
    /** Normalised labels that identify this post (author, caption, sound). */
    val identity: Set<String> = emptySet(),
    val signals: List<Signal> = emptyList(),
    val page: PageInfo? = null,
    /** Number of photos when only page dots are shown, which do not say which photo is current. */
    val photoCount: Int? = null,
    /** Index of the photo pager in the snapshot, when one was found. */
    val carouselNode: Int? = null,
    /** False means the pager reported it is on its final page; null means unknown. */
    val carouselCanAdvance: Boolean? = null,
    val videoProgress: Float? = null,
    /** Every readable bar. Apps keep unused ones around, so only a moving one can be trusted. */
    val videoPositions: Map<String, Float> = emptyMap(),
    val labelledNodes: Int = 0,
    /** The post is a live broadcast, which never ends by itself. */
    val isLive: Boolean = false,
)
