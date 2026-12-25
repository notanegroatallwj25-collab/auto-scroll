package com.smartscroll.detection

import com.smartscroll.platform.FeedObservation
import com.smartscroll.platform.Signal
import com.smartscroll.platform.SignalKind
import com.smartscroll.platform.confidence

/**
 * Fuses accessibility, visual, OCR and historical evidence into one classification.
 * Pure Kotlin with no Android or UI dependency. Not thread-safe: call it from one thread.
 */
class SmartDetectionEngine {
    private val tracker = PostTracker()
    private var postId = -1L
    private var carouselSeen = 0
    private var firstProgress: Float? = null
    private var progressMoved = false
    private var movedOnce = false

    fun reset() = tracker.reset()

    /** Drops all history because the scroller accepted a transition the labels did not reveal. */
    fun startNewPost() = tracker.startNewPost()

    fun evaluate(
        obs: FeedObservation,
        visual: VisualEvidence? = null,
        ocr: OcrEvidence? = null,
        feedMoved: Boolean = false,
    ): DetectionResult {
        val id = tracker.update(obs.identity, feedMoved)
        val isNewPost = id != postId
        if (isNewPost) beginPost(id)
        if (tracker.isChanging) return unknown("post is changing")

        // Visual and OCR evidence passed on the first look was gathered on the previous post.
        val extra = if (isNewPost) emptyList() else visual?.let(::visualSignals).orEmpty() + ocr?.signals.orEmpty()
        trackProgress(obs.videoProgress)
        val history = if (progressMoved) listOf(Signal(SignalKind.VIDEO, 0.75, "playback advancing")) else emptyList()
        // A still picture with advancing playback is a video that shows a still image.
        // TikTok's own "Photo" badge outranks its playback bar, which photo posts show for their music.
        val badgedPhoto = !movedOnce && obs.signals.any { it.kind == SignalKind.PHOTO }
        val signals = (obs.signals + extra + history).filterNot {
            if (badgedPhoto) it.kind == SignalKind.VIDEO && it.reason in PLAYBACK else progressMoved && it.reason == STILL
        }

        val adScore = signals.confidence(SignalKind.AD)
        val media = classifyMedia(signals)
        if (adScore >= AD_THRESHOLD) {
            return DetectionResult(
                ContentType.ADVERTISEMENT, adScore, id, media.type, media.confidence, adScore,
                signals.filter { it.kind == SignalKind.AD }.map { it.reason },
            )
        }
        return media.copy(adScore = adScore)
    }

    private fun beginPost(id: Long) {
        postId = id
        carouselSeen = 0
        firstProgress = null
        progressMoved = false
        movedOnce = false
    }

    private fun trackProgress(progress: Float?) {
        if (progress == null) return
        val first = firstProgress
        if (first == null) firstProgress = progress else if (progress - first > 0.002f) progressMoved = true
    }

    private fun visualSignals(v: VisualEvidence): List<Signal> = buildList {
        // Slow sampling (Android 11) gets fewer frames over a longer time.
        val enough = v.intervals >= MIN_INTERVALS || (v.intervals >= 2 && v.spanMs >= SLOW_SPAN_MS)
        if (enough && v.movement >= 0.6f) {
            movedOnce = true
            add(Signal(SignalKind.VIDEO, 0.85, "continuous motion"))
        } else if (movedOnce) {
            // It moved before on this same post: a paused or quiet video, not a photo.
            add(Signal(SignalKind.VIDEO, 0.7, "moved earlier"))
        } else if (v.isBlank) {
            add(Signal(SignalKind.LOADING, 0.7, "blank picture"))
        } else if (enough && v.spanMs >= STILL_SPAN_MS && v.movement == 0f) {
            add(Signal(SignalKind.PHOTO, 0.78, STILL))
        } else if (v.intervals >= 6 && v.movement <= 0.35f && v.sceneChanges > 0) {
            add(Signal(SignalKind.CAROUSEL, 0.45, "slideshow-like changes"))
        }
    }

    private fun classifyMedia(signals: List<Signal>): DetectionResult {
        val video = signals.confidence(SignalKind.VIDEO)
        val photo = signals.confidence(SignalKind.PHOTO)
        // Page counters may fade out; once a post proved to be a carousel it stays one.
        val carousel = maxOf(signals.confidence(SignalKind.CAROUSEL), carouselSeen)
        if (carousel >= CONFIDENT) carouselSeen = carousel
        val loading = signals.confidence(SignalKind.LOADING)

        fun result(type: ContentType, confidence: Int, vararg kinds: SignalKind) = DetectionResult(
            type, confidence, postId, reasons = signals.filter { it.kind in kinds }.map { it.reason },
        )
        val isPlaying = progressMoved || movedOnce
        return when {
            loading >= CONFIDENT && !isPlaying -> result(ContentType.LOADING, loading, SignalKind.LOADING)
            carousel >= CONFIDENT -> result(ContentType.MULTI_IMAGE, carousel, SignalKind.CAROUSEL)
            else -> {
                val isVideo = video >= photo
                // Contradicting evidence and a possible carousel both lower certainty.
                val rival = maxOf(minOf(video, photo), if (isVideo) 0 else carousel)
                val score = maxOf(video, photo) - rival / 2
                when {
                    score < MIN_SCORE -> unknown(if (rival > 0) "conflicting evidence" else "not enough evidence")
                    isVideo -> result(ContentType.VIDEO, score, SignalKind.VIDEO)
                    else -> result(ContentType.SINGLE_IMAGE, score, SignalKind.PHOTO)
                }
            }
        }
    }

    private fun unknown(reason: String) = DetectionResult(ContentType.UNKNOWN, 0, postId, reasons = listOf(reason))

    companion object {
        /** An ad needs an explicit label, or a badge plus a second clue. */
        const val AD_THRESHOLD = 80
        const val CONFIDENT = 70
        const val MIN_SCORE = 60
        private const val MIN_INTERVALS = 4
        private const val SLOW_SPAN_MS = 2_000L
        private const val STILL_SPAN_MS = 1_600L
        private val PLAYBACK = setOf("playback bar", "playback advancing")
        private const val STILL = "still picture"
    }
}
