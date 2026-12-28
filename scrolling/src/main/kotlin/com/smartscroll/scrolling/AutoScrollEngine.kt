package com.smartscroll.scrolling

import com.smartscroll.platform.Platform
import com.smartscroll.detection.ContentType
import com.smartscroll.detection.DetectionResult
import com.smartscroll.platform.Lexicon
import com.smartscroll.platform.PageInfo

/**
 * Decides when to scroll. A deterministic state machine: the caller feeds it an observation every few
 * hundred milliseconds and executes the returned command. "Timers" are timestamps, so leaving a state
 * cancels them by construction and nothing can fire late. Not thread-safe.
 */
class AutoScrollEngine {
    private class Pending(val token: Long, val isAd: Boolean, var sentAt: Long, var attempts: Int = 1)

    private class Carousel(var page: PageInfo?, var token: Long, var advancedAt: Long) {
        var photos = 1
        var movedAt = advancedAt
        var swipedAt: Long? = null
        var retries = 0
        var reversed = false
        var finished = false
    }

    private var postId = -1L
    private var loadedAt: Long? = null
    private var pending: Pending? = null
    private var carousel: Carousel? = null
    private var lastPhotoSwipe: Long? = null
    private var reported = false
    private var live = false
    private var adTicks = 0
    private var maxProgress = 0f
    private var lastProgress = -1f
    private var progressAt = 0L
    private var firstProgress = -1f
    private var firstProgressAt = 0L
    private var videoLength: Long? = null
    private var videoEndsAt: Long? = null
    private var videoFrom = 0L
    private var unconfirmed = 0
    private var stalled = false
    private var stalledAt = 0L
    private var stallRetries = 0
    private var accepted = false
    private val events = mutableListOf<ScrollEvent>()

    /** Forgets everything. Call it when automation starts, resumes or stops. */
    fun reset() {
        postId = -1
        live = false
        pending = null
        lastPhotoSwipe = null
        reported = false
        unconfirmed = 0
        stalled = false
        stallRetries = 0
        accepted = false
        restartTiming()
        forgetPlayback()
    }

    fun process(input: EngineInput, config: ScrollConfig): EngineOutput {
        events.clear()
        val now = input.nowMs

        if (input.platform == null || input.platform !in config.platforms) {
            pending = null
            lastPhotoSwipe = null
            restartTiming()
            forgetPlayback()
            return output(Phase.WAITING_FOR_APP)
        }
        if (input.detection != null && input.detection.postId == postId) input.videoProgress?.let { trackPlayback(it, now) }
        if (input.lastTouchMs != null && now - input.lastTouchMs < TOUCH_GRACE_MS) {
            // The user is in charge; when they stop, the current post gets its full time again.
            pending = null
            lastPhotoSwipe = null
            stalled = false
            stallRetries = 0
            unconfirmed = 0
            val browsing = carousel
            restartTiming()
            carousel = browsing?.also { keepCount(it, input) }
            return output(Phase.USER_ACTIVE)
        }
        if (!input.isFeed) return leftFeed(now)
        if (input.isBlocked) {
            restartTiming()
            return output(Phase.USER_ACTIVE)
        }
        val detection = input.detection ?: return output(Phase.ANALYSING)

        if (detection.postId != postId) beginPost(detection.postId)
        pending?.let { return awaitTransition(it, input, detection) }
        if (stalled) {
            // Nobody may be watching, so try a single swipe now and then: after 15, 30, then every 60 seconds.
            if (now - stalledAt < STALL_RETRY_MS shl stallRetries.coerceAtMost(2)) return output(Phase.STALLED)
            stalled = false
            stallRetries++
            pending = Pending(input.verticalToken, false, now, MAX_ATTEMPTS)
            return output(Phase.SCROLLING, command = ScrollCommand.NEXT_POST)
        }

        // A badge may fade out, so a post once seen live stays live. Its picture can be anything,
        // including a spinner, which is why this comes before the content rules.
        if (input.isLive) live = true
        if (live && !(config.skipAds && detection.type == ContentType.ADVERTISEMENT)) {
            val since = loadedAt ?: now.also { loadedAt = it }
            report(ContentType.VIDEO)
            return if (now - since >= config.liveMs) next(input) else output(Phase.WATCHING_LIVE, now - since, config.liveMs)
        }
        if (detection.type == ContentType.LOADING) {
            loadedAt = null // the timer starts only once the post has loaded
            return output(Phase.LOADING)
        }
        val start = loadedAt ?: now.also { loadedAt = it }
        val elapsed = now - start

        if (config.skipAds && detection.type == ContentType.ADVERTISEMENT) {
            // Two consecutive sightings, so one glitchy snapshot cannot skip a regular post.
            if (++adTicks < 2) return output(Phase.ANALYSING)
            report(ContentType.ADVERTISEMENT)
            return next(input, isAd = true)
        }
        adTicks = 0

        val confident = detection.mediaConfidence >= MIN_CONFIDENCE
        return when (detection.mediaType) {
            ContentType.MULTI_IMAGE -> if (confident) browseCarousel(input, detection, config) else unsure(input, elapsed, config)
            ContentType.SINGLE_IMAGE -> if (confident) {
                if (report(detection.type)) events += ScrollEvent.PhotoViewed
                if (elapsed >= config.photoMs) next(input) else output(Phase.VIEWING_PHOTO, elapsed, config.photoMs)
            } else unsure(input, elapsed, config)
            ContentType.VIDEO -> watchVideo(input, detection, elapsed, config)
            else -> unsure(input, elapsed, config)
        }
    }

    private fun beginPost(id: Long) {
        postId = id
        live = false
        if (pending?.isAd == true) events += ScrollEvent.AdSkipped
        pending = null
        lastPhotoSwipe = null
        reported = false
        stalled = false
        // A post id created by our own forgetPost proves nothing about the feed.
        if (accepted) accepted = false else {
            unconfirmed = 0
            stallRetries = 0
        }
        restartTiming()
        forgetPlayback()
    }

    private fun restartTiming() {
        loadedAt = null
        carousel = null
        adTicks = 0
        maxProgress = 0f
    }

    private fun forgetPlayback() {
        lastProgress = -1f
        firstProgress = -1f
        videoLength = null
        videoEndsAt = null
    }

    /** Waits for proof that the feed moved, retrying a bounded number of times. */
    private fun awaitTransition(p: Pending, input: EngineInput, detection: DetectionResult): EngineOutput {
        val now = input.nowMs
        val waited = now - p.sentAt
        val feedMoved = input.verticalToken != p.token
        return when {
            // Slow connection: the next post is still loading, so another swipe would skip it.
            detection.type == ContentType.LOADING && feedMoved -> {
                p.sentAt = now
                output(Phase.LOADING)
            }
            waited < (if (feedMoved) MOVED_TIMEOUT_MS else TRANSITION_TIMEOUT_MS) -> output(Phase.SCROLLING)
            feedMoved -> {
                // It scrolled but the post looks the same (labels hidden). Treat it as new, within limits.
                pending = null
                live = false
                reported = false
                restartTiming()
                accepted = true
                if (++unconfirmed >= MAX_UNCONFIRMED) stall(now) else output(Phase.ANALYSING).copy(forgetPost = true)
            }
            p.attempts < MAX_ATTEMPTS -> {
                p.attempts++
                p.sentAt = now
                output(Phase.SCROLLING, command = ScrollCommand.NEXT_POST)
            }
            else -> stall(now)
        }
    }

    private fun stall(now: Long): EngineOutput {
        stalledAt = now
        pending = null
        stalled = true
        return output(Phase.STALLED)
    }

    /** One photo swipe too many can open the author's profile. Undo it once, then move on. */
    private fun leftFeed(now: Long): EngineOutput {
        val swipe = lastPhotoSwipe
        if (swipe != null && now - swipe in OVERSHOOT_MIN_MS..OVERSHOOT_MAX_MS) {
            lastPhotoSwipe = null
            carousel?.finished = true
            return output(Phase.BROWSING_CAROUSEL, command = ScrollCommand.GO_BACK)
        }
        if (carousel?.finished != true && swipe == null) restartTiming()
        return output(Phase.WAITING_FOR_FEED)
    }

    /** A touch pauses a carousel but must not forget the photos already seen. */
    private fun keepCount(c: Carousel, input: EngineInput) {
        val changed = input.horizontalToken != c.token
        if (changed && (c.swipedAt != null || input.nowMs - c.movedAt >= SAME_SWIPE_MS)) {
            c.photos++
            events += ScrollEvent.PhotoViewed
        }
        if (changed) c.movedAt = input.nowMs
        c.token = input.horizontalToken
        c.page = input.page ?: c.page
        c.advancedAt = input.nowMs
        c.swipedAt = null
        c.retries = 0
    }

    private fun browseCarousel(input: EngineInput, detection: DetectionResult, config: ScrollConfig): EngineOutput {
        val now = input.nowMs
        val c = carousel ?: Carousel(input.page, input.horizontalToken, now).also {
            carousel = it
            if (report(detection.type)) events += ScrollEvent.PhotoViewed
        }
        val dwell = if (config.fastCarousel) config.carouselPhotoMs else config.photoMs

        val page = input.page
        val before = c.page
        val advanced = if (page != null && before != null) page.current != before.current
        // One swipe reports many movements; without a pause in between they belong to the same animation.
        else input.horizontalToken != c.token && (c.swipedAt != null || now - c.movedAt >= SAME_SWIPE_MS)
        if (input.horizontalToken != c.token) c.movedAt = now
        if (advanced) {
            // Some players loop from the last photo to the first by themselves.
            if (page != null && before != null && before.isLast && page.current < before.current) c.finished = true
            else {
                c.photos++
                events += ScrollEvent.PhotoViewed
            }
            c.advancedAt = now
            c.swipedAt = null
            c.retries = 0
        }
        if (page != null) c.page = page
        c.token = input.horizontalToken

        val seenAll = c.page == null && input.photoCount != null && c.photos >= input.photoCount
        val atEnd = c.finished || seenAll || c.photos >= Lexicon.MAX_PAGES ||
            (c.page?.isLast ?: (input.carouselCanAdvance == false))
        val viewed = now - c.advancedAt
        if (atEnd) return if (viewed >= dwell) next(input) else output(Phase.BROWSING_CAROUSEL, viewed, dwell)

        val swipedAt = c.swipedAt
        if (swipedAt != null) {
            if (now - swipedAt < PHOTO_TIMEOUT_MS) return output(Phase.BROWSING_CAROUSEL)
            c.retries++
            // Right-to-left layouts page the other way; only plausible before the first advance.
            if (c.retries == 1 && c.photos == 1) c.reversed = true
            if (c.retries > MAX_PHOTO_RETRIES) {
                c.finished = true
                return output(Phase.BROWSING_CAROUSEL)
            }
        } else if (viewed < dwell || now - c.movedAt < SAME_SWIPE_MS) {
            return output(Phase.BROWSING_CAROUSEL, viewed, dwell)
        }
        c.swipedAt = now
        lastPhotoSwipe = now
        return output(
            Phase.BROWSING_CAROUSEL,
            command = if (c.reversed) ScrollCommand.NEXT_PHOTO_REVERSED else ScrollCommand.NEXT_PHOTO,
        )
    }

    private fun watchVideo(input: EngineInput, detection: DetectionResult, elapsed: Long, config: ScrollConfig): EngineOutput {
        report(detection.type)
        if (config.videoMode == VideoMode.FIXED) {
            return if (elapsed >= config.videoFixedMs) next(input) else output(Phase.WATCHING_VIDEO, elapsed, config.videoFixedMs)
        }
        if (input.videoLooped) return next(input)
        val now = input.nowMs
        val progress = input.videoProgress
        if (progress != null) {
            // Shorts loop, so jumping back from near the end also means it finished.
            val ended = progress >= 0.985f || (maxProgress > 0.75f && progress < 0.2f)
            maxProgress = maxOf(maxProgress, progress)
            if (ended) return next(input)
        }
        // TikTok hides its bar after a moment; the pace seen until then tells when the video ends.
        val end = videoEndsAt
        if (end != null) return if (now >= end) next(input) else output(Phase.WATCHING_VIDEO, now - videoFrom, end - videoFrom)
        // Position known but too early to estimate the end, unless it stopped moving.
        if (progress != null && now - progressAt < config.videoMaxMs) return output(Phase.WATCHING_VIDEO)
        val limit = if (progress == null && input.platform != Platform.YOUTUBE_SHORTS) minOf(config.videoMaxMs, config.hiddenLengthMaxMs) else config.videoMaxMs
        // The limit is not when the video ends, so it is not shown as a countdown.
        return if (elapsed >= limit) next(input) else output(Phase.WATCHING_VIDEO, elapsed)
    }

    /**
     * Learns the video's length from how fast its position moves. Runs also while the user touches the
     * screen, because that is when TikTok and Instagram show their bar.
     */
    private fun trackPlayback(progress: Float, now: Long) {
        if (progress == lastProgress) return
        val jumped = lastProgress < 0f || progress < lastProgress || progress - lastProgress > 0.25f
        lastProgress = progress
        progressAt = now
        if (jumped) {
            firstProgress = progress
            firstProgressAt = now
        }
        val gained = progress - firstProgress
        val took = now - firstProgressAt
        if (gained >= 0.01f && took >= 800) videoLength = (took / gained).toLong()
        val length = videoLength ?: return
        // Slightly late is better than cutting the ending off.
        videoEndsAt = now + ((1f - progress) * length * 1.05f).toLong() + 400
        videoFrom = now - (progress * length).toLong()
    }

    private fun unsure(input: EngineInput, elapsed: Long, config: ScrollConfig): EngineOutput {
        val limit = config.unsureAfterMs ?: return output(Phase.ANALYSING)
        return if (elapsed >= limit) next(input) else output(Phase.ANALYSING, elapsed, limit)
    }

    private fun next(input: EngineInput, isAd: Boolean = false): EngineOutput {
        pending = Pending(input.verticalToken, isAd, input.nowMs)
        lastPhotoSwipe = null
        return output(Phase.SCROLLING, command = ScrollCommand.NEXT_POST)
    }

    /** Emits the detection event once per post. */
    private fun report(type: ContentType): Boolean {
        if (reported) return false
        reported = true
        events += ScrollEvent.PostDetected(type)
        return true
    }

    private fun output(phase: Phase, elapsed: Long = 0, total: Long? = null, command: ScrollCommand = ScrollCommand.NONE) =
        EngineOutput(phase, command, events.toList(), elapsed, total)

    companion object {
        const val TOUCH_GRACE_MS = 2_500L
        const val TRANSITION_TIMEOUT_MS = 2_500L
        const val MAX_ATTEMPTS = 3
        private const val STALL_RETRY_MS = 15_000L
        private const val MOVED_TIMEOUT_MS = 1_400L
        private const val MAX_UNCONFIRMED = 8
        private const val MIN_CONFIDENCE = 70
        private const val PHOTO_TIMEOUT_MS = 1_500L
        private const val SAME_SWIPE_MS = 550L
        private const val MAX_PHOTO_RETRIES = 3
        private const val OVERSHOOT_MIN_MS = 400L
        private const val OVERSHOOT_MAX_MS = 2_500L
    }
}
