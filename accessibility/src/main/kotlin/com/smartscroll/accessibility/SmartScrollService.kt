package com.smartscroll.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.smartscroll.detection.ContentType
import com.smartscroll.detection.DetectionResult
import com.smartscroll.detection.LiveProgress
import com.smartscroll.detection.LoopDetector
import com.smartscroll.detection.MotionAnalyzer
import com.smartscroll.detection.OcrEvidence
import com.smartscroll.detection.OcrInterpreter
import com.smartscroll.detection.RestartDetector
import com.smartscroll.detection.SmartDetectionEngine
import com.smartscroll.detection.VisualEvidence
import com.smartscroll.platform.Bounds
import com.smartscroll.platform.FeedObservation
import com.smartscroll.platform.Platform
import com.smartscroll.platform.PlatformAdapters
import com.smartscroll.platform.ScreenSnapshot
import com.smartscroll.platform.StoryAdapter
import com.smartscroll.scrolling.AutoScrollEngine
import com.smartscroll.scrolling.EngineInput
import com.smartscroll.scrolling.EngineOutput
import com.smartscroll.scrolling.Phase
import com.smartscroll.scrolling.ScrollCommand
import com.smartscroll.scrolling.ScrollEvent
import com.smartscroll.scrolling.StoryCommand
import com.smartscroll.scrolling.StoryEngine
import com.smartscroll.settings.SettingsRepository
import com.smartscroll.settings.UserSettings
import com.smartscroll.statistics.Statistics
import com.smartscroll.statistics.StatisticsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Connects Android to the pure engines: reads the screen, asks what to do, performs it.
 *
 * All engine state is confined to [worker], a single-threaded dispatcher. The loop exists only while
 * automation is running; otherwise the service is idle and reads nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SmartScrollService : AccessibilityService() {
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private var scope: CoroutineScope? = null

    private val verticalMoves = AtomicLong()
    private val horizontalMoves = AtomicLong()
    private val lastVerticalAt = AtomicLong()
    private val lastTouch = AtomicLong(NEVER)
    private val ownGestureUntil = AtomicLong(NEVER)

    @Volatile private var settings = UserSettings()
    @Volatile private var overlayBounds: Bounds? = null

    private lateinit var statistics: StatisticsRepository
    private lateinit var power: PowerManager
    private lateinit var overlay: FloatingControl
    private lateinit var gestures: GestureExecutor
    private lateinit var sampler: ScreenSampler

    /** Changes whenever earlier pictures stop belonging to what is on screen. */
    private val sequence = AtomicInteger()
    /** The sequence in which a restart was seen, and the video length found. */
    @Volatile private var restart: Pair<Int, Long>? = null
    @Volatile private var onFeed = false

    // Confined to worker.
    private val reader = SnapshotReader()
    private val detector = SmartDetectionEngine()
    private val engine = AutoScrollEngine()
    private val stories = StoryEngine()
    private val motion = MotionAnalyzer()
    private val loops = LoopDetector()
    private val progress = LiveProgress()
    private var looped = false
    private var loopTouch = NEVER
    private var visual: VisualEvidence? = null
    private var ocr: OcrEvidence? = null
    private var ocrDone = false
    private var ocrAdDone = false
    private var sampling: Job? = null
    private var lastSampleAt = 0L
    private var postId = -1L
    private var postSince = 0L
    private var scrolledAt = 0L
    private var sceneChanges = 0
    private var unsaved = Statistics()
    private var lastSaveAt = 0L
    private var lastTickAt = 0L
    private var lastReportAt = 0L
    private var lastSummary = ""
    private var lastLogAt = 0L

    override fun onServiceConnected() {
        scope?.cancel()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        power = getSystemService(PowerManager::class.java)
        statistics = StatisticsRepository(this)
        gestures = GestureExecutor(this)
        sampler = ScreenSampler(this)
        overlay = FloatingControl(
            this,
            onTogglePause = AutomationController::togglePause,
            onStop = AutomationController::stop,
            onTouch = {
                val now = SystemClock.uptimeMillis()
                if (now > ownGestureUntil.get()) lastTouch.set(now)
            },
        )
        s.launch { SettingsRepository(this@SmartScrollService).settings.collect { settings = it } }
        s.launch {
            AutomationController.runState.collectLatest { state ->
                when (state) {
                    RunState.STOPPED -> {
                        overlay.hide()
                        AutomationController.publish(LiveStatus())
                    }
                    RunState.PAUSED -> {
                        overlay.show()
                        overlay.update(getString(R.string.overlay_paused), paused = true, keepScreenOn = false)
                        AutomationController.publish(LiveStatus(Phase.PAUSED))
                    }
                    RunState.RUNNING -> {
                        overlay.show()
                        withContext(worker) { runLoop() } // cancelled by collectLatest on any change
                    }
                }
            }
        }
        AutomationController.setConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Content is read by the loop; events only tell us which way something moved.
        if (event?.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED) return
        val horizontal = if (android.os.Build.VERSION.SDK_INT >= 28 && (event.scrollDeltaX > 0 || event.scrollDeltaY > 0)) {
            event.scrollDeltaX > event.scrollDeltaY
        } else {
            event.maxScrollX > 0 && event.maxScrollY <= 0
        }
        if (horizontal) {
            horizontalMoves.incrementAndGet()
        } else {
            verticalMoves.incrementAndGet()
            lastVerticalAt.set(SystemClock.uptimeMillis())
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        AutomationController.setConnected(false)
        if (::overlay.isInitialized) overlay.hide()
        scope?.cancel()
        if (::sampler.isInitialized) sampler.close()
        super.onDestroy()
    }

    private suspend fun runLoop() {
        val watchStories = AutomationController.mode == RunMode.STORIES
        engine.reset()
        stories.reset()
        detector.reset()
        lastTouch.set(NEVER)
        lastTickAt = SystemClock.uptimeMillis()
        lastSaveAt = lastTickAt
        val watcher = if (watchStories) null else scope?.launch(Dispatchers.Default) { watchForRestarts() }
        try {
            while (scope?.isActive == true) {
                try {
                    if (watchStories) storyTick() else tick()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A changed or vanished UI must never take the service down. No content is logged.
                    Log.w(TAG, "Tick skipped: ${e.javaClass.simpleName}")
                }
                delay(TICK_MS)
            }
        } finally {
            watcher?.cancel()
            sampling?.cancel()
            reader.clear()
            withContext(NonCancellable) { save() }
        }
    }

    /** Runs beside the main loop, because comparing pictures needs an even rhythm. */
    private suspend fun watchForRestarts() {
        val detector = RestartDetector()
        var current = -1
        var next = SystemClock.uptimeMillis()
        while (true) {
            next += RestartDetector.STEP_MS
            delay((next - SystemClock.uptimeMillis()).coerceAtLeast(1))
            val frame = ScreenFrames.latest
            val wanted = sequence.get()
            if (wanted != current || frame == null || !onFeed) {
                current = wanted
                detector.reset()
                next = SystemClock.uptimeMillis()
                continue
            }
            if (restart?.first == current) continue
            val (w, h) = screenSize()
            val visible = overlayBounds?.let { frame.mask(it, w, h) } ?: frame
            var length = detector.add(visible)
            // After a hiccup the same picture fills the gap, so the rhythm stays even.
            while (length == null && SystemClock.uptimeMillis() - next >= RestartDetector.STEP_MS) {
                next += RestartDetector.STEP_MS
                length = detector.add(visible)
            }
            if (length != null) restart = current to length
        }
    }

    private suspend fun tick() {
        val now = SystemClock.uptimeMillis()
        val root = if (power.isInteractive) rootInActiveWindow else null
        val platform = Platform.fromPackage(root?.packageName?.toString())?.takeIf { it in settings.platforms }
        val observation = (if (root != null && platform != null) observe(root, platform, now) else null)
            ?.let { it.copy(videoProgress = progress.filter(it.videoPositions, now)) }

        onFeed = observation?.isFeed == true && !observation.isBlocked
        var detection: DetectionResult? = null
        if (observation?.isFeed == true && !observation.isBlocked) {
            // Ignore the tail of the animation that brought this post in.
            val movedAt = lastVerticalAt.get()
            val since = if (scrolledAt > postSince) scrolledAt else postSince + 700
            val feedMoved = movedAt > since && now - movedAt < 2_500
            detection = detector.evaluate(observation, visual, ocr, feedMoved)
            if (detection.postId != postId) beginPost(detection.postId, now)
            sampleIfUseful(observation, detection, now)
        } else {
            // Another screen was visible: earlier frames say nothing about the post any more.
            clearVisual()
        }

        // A touch may pause or seek, which breaks the picture sequence.
        if (loopTouch != lastTouch.get()) {
            loopTouch = lastTouch.get()
            loops.reset()
            looped = false
            sequence.incrementAndGet()
        }
        if (restart?.first == sequence.get() && observation?.videoProgress == null) looped = true
        val output = engine.process(
            EngineInput(
                nowMs = now,
                platform = platform,
                isFeed = observation?.isFeed == true,
                isBlocked = observation?.isBlocked == true,
                detection = detection,
                page = observation?.page ?: ocr?.page,
                photoCount = observation?.photoCount,
                carouselCanAdvance = observation?.carouselCanAdvance,
                verticalToken = verticalMoves.get(),
                horizontalToken = horizontalMoves.get() +
                    if (observation?.carouselNode == null) sceneChanges else 0, // the pager reports its own moves, without delay
                videoProgress = observation?.videoProgress,
                isLive = observation?.isLive == true || (platform == Platform.TIKTOK && ocr?.isLive == true),
                videoLooped = looped,
                lastTouchMs = lastTouch.get().takeIf { it != NEVER },
            ),
            settings.toScrollConfig(),
        )
        if (output.forgetPost) detector.startNewPost()
        record(output, platform, detection, observation, now)
        execute(output.command, observation)
    }

    private suspend fun storyTick() {
        val now = SystemClock.uptimeMillis()
        val root = if (power.isInteractive) rootInActiveWindow else null
        val platform = Platform.fromPackage(root?.packageName?.toString())
            ?.takeIf { it in settings.platforms && it in StoryAdapter.platforms }
        val story = if (root != null && platform != null) StoryAdapter.observe(platform, readScreen(root, now)) else null
        val output = stories.process(now, story, lastTouch.get().takeIf { it != NEVER })

        val summary = "${platform?.name} stories ${output.phase} ${story?.screen} canOpen=${story?.openNode != null}"
        if (summary != lastSummary || output.command != StoryCommand.NONE) {
            lastSummary = summary
            Log.i(TAG, "$summary command=${output.command}")
        }
        val active = output.phase !in IDLE_PHASES
        if (active) unsaved = unsaved.copy(activeMs = unsaved.activeMs + (now - lastTickAt).coerceIn(0, 2_000))
        lastTickAt = now
        AutomationController.publish(LiveStatus(output.phase, platform))
        withContext(Dispatchers.Main.immediate) {
            overlay.update(statusText(EngineOutput(output.phase)), paused = false, keepScreenOn = active)
        }
        when (output.command) {
            StoryCommand.NONE -> Unit
            StoryCommand.OPEN -> {
                // The label can sit on a child of the part that reacts to a click.
                var node = story?.openNode?.let(reader::nodeAt)
                while (node != null && !node.isClickable) node = node.parent
                node?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            StoryCommand.NEXT -> {
                val (w, h) = screenSize()
                gesture(50) { gestures.tapNextStory(w, h, story?.mirrored == true) }
            }
            StoryCommand.FINISH -> {
                withContext(Dispatchers.Main.immediate) {
                    Toast.makeText(this@SmartScrollService, R.string.stories_finished, Toast.LENGTH_LONG).show()
                }
                AutomationController.stop()
            }
        }
    }

    private fun observe(root: AccessibilityNodeInfo, platform: Platform, now: Long): FeedObservation =
        PlatformAdapters.forPlatform(platform).observe(readScreen(root, now))

    private fun readScreen(root: AccessibilityNodeInfo, now: Long): ScreenSnapshot {
        val (width, height) = screenSize()
        val snapshot = reader.read(root, width, height)
        if (now - lastReportAt > 3_000) {
            lastReportAt = now
            AutomationController.publishLayout(snapshot.toLayoutReport())
        }
        return snapshot
    }

    private fun screenSize(): Pair<Int, Int> {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            return b.width() to b.height()
        }
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(m)
        return m.widthPixels to m.heightPixels
    }

    private fun beginPost(id: Long, now: Long) {
        postId = id
        postSince = now
        ocr = null
        ocrDone = false
        ocrAdDone = false
        progress.reset()
        clearVisual()
    }

    private fun clearVisual() {
        sampling?.cancel()
        sampling = null
        visual = null
        motion.reset()
        loops.reset()
        looped = false
        sequence.incrementAndGet()
    }

    /** Screenshots cost battery, so they are taken only while the answer is open or can still change. */
    private fun sampleIfUseful(observation: FeedObservation, detection: DetectionResult, now: Long) {
        if (!sampler.isSupported || sampling?.isActive == true || now - postSince < SETTLE_MS) return
        if (detection.type == ContentType.ADVERTISEMENT && settings.skipAds) return
        val adDoubt = detection.adScore in 20 until SmartDetectionEngine.AD_THRESHOLD
        val wantsText = now - postSince > 800 && ((adDoubt && !ocrAdDone) || (observation.labelledNodes < 4 && !ocrDone))
        val interval = when (detection.mediaType) {
            // Without a playback position, keep looking for the moment the video starts over.
            ContentType.VIDEO -> if (wantsText) SAMPLE_MS else if (observation.videoProgress == null && !looped && ScreenFrames.latest == null) 1_000L else return
            // Keep checking photos: a slow video may start playing after its poster image.
            ContentType.SINGLE_IMAGE -> 900L
            else -> SAMPLE_MS
        }.coerceAtLeast(if (android.os.Build.VERSION.SDK_INT < 31) 1_050L else 0L) // Android 11 allows one per second
        if (now - lastSampleAt < interval) return
        lastSampleAt = now

        val sampledPost = postId
        val job = SupervisorJob()
        sampling = job
        scope?.launch(worker) {
            try {
                val bitmap = sampler.capture() ?: return@launch
                try {
                    val (w, h) = bitmap.width to bitmap.height
                    val frame = withContext(Dispatchers.Default) { sampler.toLuma(bitmap) }
                        .let { f -> overlayBounds?.let { f.mask(it, w, h) } ?: f }
                    if (sampledPost != postId || sampling !== job) return@launch
                    val before = visual?.sceneChanges ?: 0
                    if (detection.mediaType == ContentType.VIDEO || visual != null) {
                        looped = looped || loops.add(frame, SystemClock.uptimeMillis())
                    }
                    val evidence = motion.add(frame, SystemClock.uptimeMillis())
                    if (evidence.sceneChanges > before) sceneChanges++
                    visual = evidence
                    if (wantsText) {
                        ocrDone = true
                        if (adDoubt) ocrAdDone = true
                        val lines = sampler.readText(bitmap)
                        if (sampledPost == postId) ocr = OcrInterpreter.interpret(lines)
                    }
                } finally {
                    bitmap.recycle()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Visual analysis skipped", e)
            } finally {
                job.cancel()
            }
        }
    }

    private suspend fun execute(command: ScrollCommand, observation: FeedObservation?) {
        val feed = observation?.feedBounds ?: screenSize().let { (w, h) -> Bounds(0, 0, w, h) }
        val duration = settings.speed.gestureMs
        when (command) {
            ScrollCommand.NONE -> Unit
            ScrollCommand.NEXT_POST -> {
                scrolledAt = SystemClock.uptimeMillis()
                gesture(duration) { gestures.swipeUp(feed, duration) }
            }
            ScrollCommand.NEXT_PHOTO, ScrollCommand.NEXT_PHOTO_REVERSED -> {
                // The pager's own action cannot overshoot into the author's profile, so prefer it.
                val pager = observation?.carouselNode?.takeIf { observation.carouselCanAdvance == true }?.let(reader::nodeAt)
                val scrolled = pager?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
                if (!scrolled) {
                    gesture(duration) {
                        gestures.swipeSideways(feed, command == ScrollCommand.NEXT_PHOTO, duration)
                    }
                }
            }
            ScrollCommand.GO_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private suspend fun gesture(durationMs: Long, block: suspend () -> Boolean) {
        ownGestureUntil.set(SystemClock.uptimeMillis() + durationMs + 300)
        // Android cancels an injected gesture when a finger lands on the screen.
        if (!block()) lastTouch.set(SystemClock.uptimeMillis())
    }

    private suspend fun record(output: EngineOutput, platform: Platform?, detection: DetectionResult?, observation: FeedObservation?, now: Long) {
        val state = when {
            observation?.isBlocked == true -> "blocked (${observation.blockReason})"
            observation?.isFeed == true -> "feed"
            else -> "no feed"
        }
        val summary = "${platform?.name} $state ${output.phase} ${detection?.type} ${detection?.reasons?.distinct()}"
        if (summary != lastSummary || output.command != ScrollCommand.NONE || now - lastLogAt > 5_000) {
            lastLogAt = now
            lastSummary = summary
            Log.i(TAG, "$summary post=${detection?.postId} photos=${observation?.photoCount} more=${observation?.carouselCanAdvance} position=${observation?.videoProgress} live=${observation?.isLive == true || ocr?.isLive == true} smooth=${ScreenFrames.latest != null} looped=$looped ${restart?.takeIf { it.first == sequence.get() }?.let { "restart=${it.second}ms" } ?: loops.evidence.orEmpty()} watched=${output.elapsedMs} left=${output.totalMs?.let { it - output.elapsedMs }} command=${output.command}") // never contains post content
        }
        for (event in output.events) {
            unsaved += event
            if (event is ScrollEvent.PostDetected && platform != null && detection != null) {
                AutomationController.publish(
                    Decision(System.currentTimeMillis(), platform, event.type, detection.confidence, detection.reasons.distinct()),
                )
            }
        }
        val active = output.phase !in IDLE_PHASES
        if (active) unsaved = unsaved.copy(activeMs = unsaved.activeMs + (now - lastTickAt).coerceIn(0, 2_000))
        lastTickAt = now
        if (now - lastSaveAt > 5_000) {
            lastSaveAt = now
            save()
        }
        AutomationController.publish(
            LiveStatus(output.phase, platform, detection?.type, detection?.confidence ?: 0, output.elapsedMs, output.totalMs),
        )
        withContext(Dispatchers.Main.immediate) {
            overlay.update(statusText(output), paused = false, keepScreenOn = active)
            overlayBounds = overlay.bounds()
        }
    }

    private suspend fun save() {
        val delta = unsaved
        unsaved = Statistics()
        statistics.add(delta)
    }

    private fun statusText(o: EngineOutput): String {
        val left = o.totalMs?.let { ((it - o.elapsedMs).coerceAtLeast(0) + 999) / 1000 }
        return when (o.phase) {
            Phase.VIEWING_PHOTO -> getString(R.string.overlay_photo, left ?: 0)
            Phase.BROWSING_CAROUSEL -> getString(R.string.overlay_carousel)
            Phase.WATCHING_VIDEO -> if (left == null) getString(R.string.overlay_video) else getString(R.string.overlay_video_left, left)
            Phase.WATCHING_LIVE -> getString(R.string.overlay_live, left ?: 0)
            Phase.WAITING_FOR_STORY -> getString(R.string.overlay_open_story)
            Phase.WATCHING_STORIES -> getString(R.string.overlay_stories)
            Phase.SCROLLING -> getString(R.string.overlay_next)
            Phase.LOADING -> getString(R.string.overlay_loading)
            Phase.USER_ACTIVE -> getString(R.string.overlay_you)
            Phase.STALLED -> getString(R.string.overlay_stalled)
            Phase.ANALYSING -> getString(R.string.overlay_looking)
            Phase.WAITING_FOR_APP, Phase.WAITING_FOR_FEED -> getString(R.string.overlay_waiting)
            Phase.STOPPED, Phase.PAUSED -> getString(R.string.overlay_paused)
        }
    }

    private companion object {
        const val TAG = "SmartScroll"
        const val TICK_MS = 200L
        const val SAMPLE_MS = 400L
        const val SETTLE_MS = 400L
        const val NEVER = Long.MIN_VALUE
        val IDLE_PHASES = setOf(Phase.STOPPED, Phase.PAUSED, Phase.WAITING_FOR_APP, Phase.WAITING_FOR_FEED, Phase.WAITING_FOR_STORY, Phase.STALLED)
    }
}
