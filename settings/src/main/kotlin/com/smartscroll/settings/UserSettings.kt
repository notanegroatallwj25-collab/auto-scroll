package com.smartscroll.settings

import com.smartscroll.platform.Platform
import com.smartscroll.scrolling.ScrollConfig
import com.smartscroll.scrolling.VideoMode

enum class ScrollSpeed(val label: String, val gestureMs: Long, val carouselPhotoMs: Long) {
    RELAXED("Relaxed", 450, 3_000),
    NORMAL("Normal", 280, 1_500),
    FAST("Fast", 160, 600),
}

data class UserSettings(
    val photoSeconds: Int = 15,
    val skipAds: Boolean = true,
    val fastCarousel: Boolean = true,
    val videoMode: VideoMode = VideoMode.WATCH_TO_END,
    val videoSeconds: Int = 15,
    val videoMaxSeconds: Int = 90,
    val liveSeconds: Int = 15,
    /** Use smooth screen capture, which Android asks about on every start. */
    val exactEndings: Boolean = false,
    val scrollWhenUnsure: Boolean = false,
    val speed: ScrollSpeed = ScrollSpeed.NORMAL,
    val platforms: Set<Platform> = Platform.entries.toSet(),
    /** The user read and accepted what the Accessibility permission is used for. */
    val disclosureAccepted: Boolean = false,
) {
    fun toScrollConfig() = ScrollConfig(
        photoMs = photoSeconds * 1_000L,
        skipAds = skipAds,
        fastCarousel = fastCarousel,
        carouselPhotoMs = speed.carouselPhotoMs,
        videoMode = videoMode,
        videoFixedMs = videoSeconds * 1_000L,
        videoMaxMs = videoMaxSeconds * 1_000L,
        liveMs = liveSeconds * 1_000L,
        unsureAfterMs = if (scrollWhenUnsure) UNSURE_SECONDS * 1_000L else null,
        platforms = platforms,
    )

    companion object {
        val PHOTO_PRESETS = listOf(2, 3, 5, 7, 10, 15)
        val SECONDS_RANGE = 1..300
        const val UNSURE_SECONDS = 20
    }
}
