package com.smartscroll.ui

import com.smartscroll.accessibility.LiveStatus
import com.smartscroll.accessibility.RunState
import com.smartscroll.detection.ContentType
import com.smartscroll.scrolling.Phase

/** STOPPED: switched on in Android settings, but the system killed the service and did not restart it. */
internal enum class AccessState { OFF, STOPPED, ON }

internal fun ContentType.label() = when (this) {
    ContentType.SINGLE_IMAGE -> "Photo"
    ContentType.MULTI_IMAGE -> "Carousel"
    ContentType.VIDEO -> "Video"
    ContentType.ADVERTISEMENT -> "Ad"
    ContentType.LOADING -> "Loading"
    ContentType.UNKNOWN -> "Not sure"
}

internal fun statusLabel(run: RunState, live: LiveStatus) = when (run) {
    RunState.STOPPED -> "Ready when you are"
    RunState.PAUSED -> "Paused"
    RunState.RUNNING -> when (live.phase) {
        Phase.WAITING_FOR_APP, Phase.STOPPED, Phase.PAUSED -> "On. Open a video app to begin"
        Phase.WAITING_FOR_FEED -> "Open the short-video feed"
        Phase.USER_ACTIVE -> "Waiting while you use the app"
        Phase.LOADING -> "Post is loading"
        Phase.ANALYSING -> "Checking the post"
        Phase.VIEWING_PHOTO -> "Showing a photo"
        Phase.BROWSING_CAROUSEL -> "Browsing a carousel"
        Phase.WATCHING_VIDEO -> "Playing a video"
        Phase.WATCHING_LIVE -> "Watching a LIVE"
        Phase.WAITING_FOR_STORY -> "Open the first story to begin"
        Phase.WATCHING_STORIES -> "Going through stories"
        Phase.SCROLLING -> "Moving to the next post"
        Phase.STALLED -> "The feed stopped responding. Swipe once to continue"
    }
}

internal fun durationLabel(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
        minutes > 0 -> "$minutes min"
        else -> "${ms / 1000} s"
    }
}
