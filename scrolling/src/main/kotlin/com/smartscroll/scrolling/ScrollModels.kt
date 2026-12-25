package com.smartscroll.scrolling

import com.smartscroll.detection.ContentType
import com.smartscroll.detection.DetectionResult
import com.smartscroll.platform.PageInfo
import com.smartscroll.platform.Platform

enum class VideoMode { WATCH_TO_END, FIXED }

data class ScrollConfig(
    val photoMs: Long = 15_000,
    val skipAds: Boolean = true,
    val fastCarousel: Boolean = true,
    /** Time per photo while browsing a carousel quickly. */
    val carouselPhotoMs: Long = 1_500,
    val videoMode: VideoMode = VideoMode.WATCH_TO_END,
    val videoFixedMs: Long = 15_000,
    /** Used by WATCH_TO_END when the app exposes no playback position, or it stops moving. */
    val videoMaxMs: Long = 90_000,
    /** TikTok and Instagram hide the bar on short videos only, so without a moving bar a lower limit is enough. */
    val hiddenLengthMaxMs: Long = 35_000,
    /** Time on a live broadcast. */
    val liveMs: Long = 15_000,
    /** Null: stay on unrecognised posts until the user scrolls. */
    val unsureAfterMs: Long? = null,
    val platforms: Set<Platform> = Platform.entries.toSet(),
)

enum class ScrollCommand { NONE, NEXT_POST, NEXT_PHOTO, NEXT_PHOTO_REVERSED, GO_BACK }

enum class Phase {
    STOPPED, PAUSED, WAITING_FOR_APP, WAITING_FOR_FEED, USER_ACTIVE, LOADING,
    ANALYSING, VIEWING_PHOTO, BROWSING_CAROUSEL, WATCHING_VIDEO, WATCHING_LIVE, WAITING_FOR_STORY, WATCHING_STORIES, SCROLLING, STALLED,
}

sealed interface ScrollEvent {
    data class PostDetected(val type: ContentType) : ScrollEvent
    data object PhotoViewed : ScrollEvent
    data object AdSkipped : ScrollEvent
}

data class EngineInput(
    val nowMs: Long,
    /** Foreground platform, or null when none is in front or the screen is off. */
    val platform: Platform?,
    val isFeed: Boolean = false,
    val isBlocked: Boolean = false,
    val detection: DetectionResult? = null,
    val page: PageInfo? = null,
    /** Total photos when the current one is unknown. */
    val photoCount: Int? = null,
    val carouselCanAdvance: Boolean? = null,
    /** Changes whenever the feed reported a vertical movement. */
    val verticalToken: Long = 0,
    /** Changes whenever a horizontal movement or a full picture change was observed. */
    val horizontalToken: Long = 0,
    val videoProgress: Float? = null,
    /** The post is a live broadcast. */
    val isLive: Boolean = false,
    /** The video was seen starting over. */
    val videoLooped: Boolean = false,
    /** Time of the last manual touch, or null. */
    val lastTouchMs: Long? = null,
)

data class EngineOutput(
    val phase: Phase,
    val command: ScrollCommand = ScrollCommand.NONE,
    val events: List<ScrollEvent> = emptyList(),
    val elapsedMs: Long = 0,
    /** Null when the current phase has no fixed length. */
    val totalMs: Long? = null,
    /** The feed moved but detection still reports the old post; its history must be dropped. */
    val forgetPost: Boolean = false,
)
