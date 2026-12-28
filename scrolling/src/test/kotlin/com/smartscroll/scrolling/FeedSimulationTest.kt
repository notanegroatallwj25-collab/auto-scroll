package com.smartscroll.scrolling

import com.smartscroll.detection.*
import com.smartscroll.platform.*
import org.junit.Assert.*
import org.junit.Test

/** Drives the real adapter, detector and engine against a scripted Instagram-like feed in virtual time. */
class FeedSimulationTest {
    private enum class Kind { PHOTO, CAROUSEL, VIDEO, AD }
    private class Post(val kind: Kind, val photos: Int = 1, val loadMs: Long = 0, val lengthMs: Long = 8_000, val hiddenBar: Boolean = false)

    private inner class Sim(val posts: List<Post>, val config: ScrollConfig = ScrollConfig(photoMs = 5_000)) {
        var now = 0L
        var index = 0
        var photo = 1
        var shownAt = 0L
        var frozen = false            // swipes have no effect
        var rtl = false
        var touch: Long? = null
        var platform: Platform? = Platform.INSTAGRAM_REELS
        var profileOpen = false
        var hideLastPage = false      // app gives no page numbers
        var commands = mutableListOf<Pair<Long, ScrollCommand>>()
        var events = mutableListOf<ScrollEvent>()
        val leftAt = mutableMapOf<Int, Long>()
        val arrivedAt = mutableMapOf(0 to 0L)
        val photosSeen = mutableMapOf<Int, Int>()
        lateinit var last: EngineOutput
        private var vToken = 0L
        private var hToken = 0L
        private val detector = SmartDetectionEngine()
        private val engine = AutoScrollEngine()
        private val adapter = InstagramReelsAdapter()

        private fun snapshot(): ScreenSnapshot {
            val p = posts[index]
            var i = 0
            fun n(t: Int, text: String = "", id: String = "", hgt: Int = 50, f: (UiNode) -> UiNode = { it }) =
                f(UiNode(i++, Bounds(0, t, 1000, t + hgt), viewId = id, text = text))
            val nodes = mutableListOf<UiNode>()
            if (!profileOpen) nodes += n(0, id = "clips_viewer_view_pager", hgt = 2200) { it.copy(scrollable = true) }
            val loaded = now - shownAt >= p.loadMs
            if (!loaded) nodes += UiNode(i++, Bounds(490, 1100, 590, 1200), className = "android.widget.ProgressBar")
            else {
                nodes += n(1800, "author${letters(index)}"); nodes += n(1900, "caption for ${letters(index)}")
                if (p.kind == Kind.AD) nodes += n(1950, "Sponsored")
                if (p.kind == Kind.CAROUSEL) {
                    if (!hideLastPage) nodes += n(200, "$photo/${p.photos}")
                    nodes += n(300, id = "carousel_media_group", hgt = 1200) { it.copy(scrollable = true, columnCount = 3) }
                }
                if (p.kind == Kind.VIDEO && !p.hiddenBar) {
                    val pos = ((now - shownAt - p.loadMs) % p.lengthMs).toFloat() / p.lengthMs
                    nodes += n(2150, id = "video_seek") { it.copy(progress = pos) }
                }
            }
            return ScreenSnapshot("com.instagram.android", 1080, 2400, nodes)
        }
        private fun letters(i: Int) = "post" + ('a' + i)

        fun step() {
            val p = posts[index]
            val obs = adapter.observe(snapshot())
            val age = now - shownAt - p.loadMs
            val visual = if (age >= 1_800) VisualEvidence(5, age, if (p.kind == Kind.VIDEO) 1f else 0f, 0, false) else null
            val det = if (obs.isFeed && !obs.isBlocked) detector.evaluate(obs, visual) else null
            last = engine.process(EngineInput(now, platform, obs.isFeed, obs.isBlocked, det, obs.page, obs.photoCount, obs.carouselCanAdvance.takeIf { !hideLastPage }, vToken, hToken, obs.videoProgress, lastTouchMs = touch), config)
            events += last.events
            if (last.command != ScrollCommand.NONE) { commands += now to last.command; apply(last.command) }
            now += 200
        }
        private fun apply(c: ScrollCommand) {
            when (c) {
                ScrollCommand.NEXT_POST -> if (!frozen && index < posts.lastIndex) {
                    leftAt[index] = now; photosSeen[index] = photo
                    index++; photo = 1; shownAt = now; vToken++; arrivedAt[index] = now
                }
                ScrollCommand.NEXT_PHOTO, ScrollCommand.NEXT_PHOTO_REVERSED -> {
                    if ((c == ScrollCommand.NEXT_PHOTO_REVERSED) == rtl) {
                        if (photo < posts[index].photos) { photo++; hToken++ } else profileOpen = true
                    }
                }
                ScrollCommand.GO_BACK -> profileOpen = false
                else -> Unit
            }
        }
        fun runFor(ms: Long) { val end = now + ms; while (now < end) step() }
        fun stay(i: Int) = leftAt.getValue(i) - arrivedAt.getValue(i)
    }

    private val filler = Post(Kind.VIDEO, lengthMs = 600_000)

    @Test fun mixedFeed() {
        val s = Sim(listOf(Post(Kind.PHOTO), Post(Kind.CAROUSEL, 6), Post(Kind.AD), Post(Kind.VIDEO), Post(Kind.PHOTO), filler))
        s.runFor(60_000)
        assertEquals(5, s.index)
        assertTrue("photo ${s.stay(0)}", s.stay(0) in 5_000..5_600)
        assertEquals("whole carousel browsed", 6, s.photosSeen[1])
        assertTrue("carousel ${s.stay(1)}", s.stay(1) in 9_000..12_500)
        assertTrue("ad ${s.stay(2)}", s.stay(2) <= 1_000)
        assertTrue("video ${s.stay(3)}", s.stay(3) in 7_600..8_800)
        assertEquals(1, s.events.count { it == ScrollEvent.AdSkipped })
        assertEquals(8, s.events.count { it == ScrollEvent.PhotoViewed })
        assertEquals(6, s.events.count { it is ScrollEvent.PostDetected })
        assertEquals("no duplicate scrolls", 5, s.commands.count { it.second == ScrollCommand.NEXT_POST })
    }

    @Test fun photoTimerStartsAfterLoading() {
        val s = Sim(listOf(Post(Kind.PHOTO, loadMs = 7_000), filler), ScrollConfig(photoMs = 3_000))
        s.runFor(15_000)
        assertTrue("${s.stay(0)}", s.stay(0) in 10_000..10_600)
    }

    @Test fun slowNextPostIsNotSkipped() {
        val s = Sim(listOf(Post(Kind.PHOTO), Post(Kind.PHOTO, loadMs = 20_000), filler))
        s.runFor(25_000)
        assertEquals(1, s.index)
        s.runFor(10_000)
        assertEquals(2, s.index)
    }

    @Test fun adsStayWhenSkippingIsOff() {
        val s = Sim(listOf(Post(Kind.AD), filler), ScrollConfig(photoMs = 5_000, skipAds = false))
        s.runFor(4_000); assertEquals(0, s.index)
        s.runFor(2_000); assertEquals(1, s.index)
    }

    @Test fun failedSwipesPauseThenRecover() {
        val s = Sim(listOf(Post(Kind.PHOTO), filler)).apply { frozen = true }
        s.runFor(20_000)
        assertEquals(3, s.commands.size)
        assertEquals(Phase.STALLED, s.last.phase)
        s.runFor(100_000)
        assertEquals("only single, spaced retries", 5, s.commands.size)
        s.frozen = false
        s.runFor(60_000)
        assertEquals("goes on once the app responds again", 1, s.index)
    }

    @Test fun touchPausesAndRestartsTheTimer() {
        val s = Sim(listOf(Post(Kind.PHOTO), filler))
        s.runFor(4_000); s.touch = s.now; s.step()
        assertEquals(Phase.USER_ACTIVE, s.last.phase)
        s.runFor(7_000); assertEquals(0, s.index)
        s.runFor(1_500); assertEquals(1, s.index)
    }

    @Test fun leavingTheAppCancelsTheTimer() {
        val s = Sim(listOf(Post(Kind.PHOTO), filler))
        s.runFor(4_000); s.platform = null; s.runFor(30_000)
        assertTrue(s.commands.isEmpty()); assertEquals(Phase.WAITING_FOR_APP, s.last.phase)
        s.platform = Platform.INSTAGRAM_REELS; s.runFor(4_000); assertEquals(0, s.index)
        s.runFor(1_800); assertEquals(1, s.index)
    }

    @Test fun disabledPlatformIsLeftAlone() {
        val s = Sim(listOf(Post(Kind.AD), filler), ScrollConfig(platforms = setOf(Platform.TIKTOK)))
        s.runFor(10_000); assertTrue(s.commands.isEmpty())
    }

    @Test fun rightToLeftCarousel() {
        val s = Sim(listOf(Post(Kind.CAROUSEL, 4), filler)).apply { rtl = true }
        s.runFor(12_000)
        assertEquals(4, s.photosSeen[0]); assertEquals(1, s.index)
    }

    @Test fun overshootIntoProfileIsUndone() {
        val s = Sim(listOf(Post(Kind.CAROUSEL, 3), filler)).apply { hideLastPage = true }
        s.runFor(12_000)
        assertEquals(1, s.commands.count { it.second == ScrollCommand.GO_BACK })
        assertFalse(s.profileOpen); assertEquals(3, s.photosSeen[0]); assertEquals(1, s.index)
    }

    @Test fun slowCarouselUsesPhotoTimePerPhoto() {
        val s = Sim(listOf(Post(Kind.CAROUSEL, 3), filler), ScrollConfig(photoMs = 2_000, fastCarousel = false))
        s.runFor(12_000)
        assertEquals(3, s.photosSeen[0]); assertTrue("${s.stay(0)}", s.stay(0) >= 6_000)
    }

    @Test fun videoModes() {
        val fixed = Sim(listOf(Post(Kind.VIDEO, lengthMs = 60_000), filler), ScrollConfig(videoMode = VideoMode.FIXED, videoFixedMs = 10_000))
        fixed.runFor(12_000); assertTrue("${fixed.stay(0)}", fixed.stay(0) in 10_000..10_600)
        val capped = Sim(listOf(Post(Kind.VIDEO, hiddenBar = true), filler), ScrollConfig(videoMaxMs = 30_000))
        capped.runFor(29_000); assertEquals(0, capped.index)
        capped.runFor(2_000); assertEquals(1, capped.index)
    }

    private fun drive(engine: AutoScrollEngine, now: Long, type: ContentType, h: Long = 0, count: Int? = null, can: Boolean? = null, progress: Float? = null) =
        engine.process(EngineInput(now, Platform.TIKTOK, true, detection = DetectionResult(type, 90, 1), photoCount = count, carouselCanAdvance = can, horizontalToken = h, videoProgress = progress), ScrollConfig())

    /** Dots only, a pager that never reports its end, and several movement events per swipe. */
    @Test fun dotsOnlyCarouselShowsEveryPhotoOnce() {
        val e = AutoScrollEngine()
        var token = 0L; var swipes = 0; var swipedAt = -10_000L; var now = 0L; var left = false
        while (now < 30_000 && !left) {
            if (now - swipedAt in 1..1_100) token += 3 // a long animation
            when (drive(e, now, ContentType.MULTI_IMAGE, token, count = 5, can = true).command) {
                ScrollCommand.NEXT_PHOTO -> { swipes++; swipedAt = now }
                ScrollCommand.NEXT_POST -> left = true
                else -> Unit
            }
            now += 200
        }
        assertTrue(left); assertEquals(4, swipes)
    }

    @Test fun frozenPlaybackPositionDoesNotHoldForever() {
        val e = AutoScrollEngine()
        assertTrue((0L..89_000L step 200).all { drive(e, it, ContentType.VIDEO, progress = 0.3f).command == ScrollCommand.NONE })
        assertEquals(ScrollCommand.NEXT_POST, drive(e, 90_400, ContentType.VIDEO, progress = 0.3f).command)
    }

    /** The feed reports movement but every post looks identical: go on a few times, then only rarely. */
    @Test fun unprovenTransitionsAreBounded() {
        val e = AutoScrollEngine()
        var token = 0L; var id = 1L; var scrolls = 0; var last: EngineOutput? = null
        for (now in 0L..200_000L step 200) {
            last = e.process(EngineInput(now, Platform.TIKTOK, true, detection = DetectionResult(ContentType.VIDEO, 90, id), verticalToken = token), ScrollConfig(videoMaxMs = 3_000))
            if (last.command == ScrollCommand.NEXT_POST) { scrolls++; token++ }
            if (last.forgetPost) id++
        }
        assertEquals(8 + 3, scrolls); assertEquals(Phase.STALLED, last!!.phase)
    }

    /** TikTok shows its bar for two seconds only; a 30 s video must still play to its end. */
    @Test fun hiddenBarStillPlaysToTheEnd() {
        val e = AutoScrollEngine()
        var now = 0L; var left = -1L
        while (now < 60_000 && left < 0) {
            val p = if (now <= 2_000) now / 30_000f else null
            if (drive(e, now, ContentType.VIDEO, progress = p).command == ScrollCommand.NEXT_POST) left = now
            now += 200
        }
        assertTrue("$left", left in 29_500..33_000)
    }

    @Test fun loopedVideoMovesOn() {
        val e = AutoScrollEngine()
        fun at(now: Long, looped: Boolean) = e.process(EngineInput(now, Platform.TIKTOK, true, detection = DetectionResult(ContentType.VIDEO, 90, 1), videoLooped = looped), ScrollConfig())
        assertEquals(ScrollCommand.NONE, at(0, false).command)
        assertEquals(ScrollCommand.NEXT_POST, at(12_000, true).command)
    }

    /** The bar appears only while the screen is touched; its position is still learned. */
    @Test fun positionIsLearnedDuringTouch() {
        val e = AutoScrollEngine()
        var left = -1L; var now = 0L
        while (now < 60_000 && left < 0) {
            val o = e.process(EngineInput(now, Platform.TIKTOK, true, detection = DetectionResult(ContentType.VIDEO, 90, 1),
                videoProgress = if (now in 2_000..5_000) now / 20_000f else null, lastTouchMs = if (now >= 2_000) 2_000 else null), ScrollConfig())
            if (o.command == ScrollCommand.NEXT_POST) left = now
            now += 200
        }
        assertTrue("$left", left in 19_800..22_500)
    }

    /** Touching the screen in the middle of a carousel pauses it without starting the count again. */
    @Test fun touchKeepsTheCarouselCount() {
        val e = AutoScrollEngine()
        var token = 0L; var swipes = 0; var swipedAt = -10_000L; var now = 0L; var left = false; var touch: Long? = null
        while (now < 40_000 && !left) {
            if (now - swipedAt in 1..400) token++
            if (swipes == 2 && touch == null && now - swipedAt > 1_000) touch = now
            val o = e.process(EngineInput(now, Platform.TIKTOK, true, detection = DetectionResult(ContentType.MULTI_IMAGE, 90, 1), photoCount = 4, horizontalToken = token, lastTouchMs = touch), ScrollConfig())
            when (o.command) {
                ScrollCommand.NEXT_PHOTO -> { swipes++; swipedAt = now }
                ScrollCommand.NEXT_POST -> left = true
                else -> Unit
            }
            now += 200
        }
        assertTrue(left); assertEquals(3, swipes)
    }

    @Test fun liveBroadcastMovesOnAfterItsOwnTime() {
        for (type in listOf(ContentType.VIDEO, ContentType.UNKNOWN, ContentType.LOADING)) {
            val e = AutoScrollEngine()
            // The badge fades out after three seconds.
            fun at(now: Long, post: Long = 1) = e.process(EngineInput(now, Platform.TIKTOK, true, detection = DetectionResult(type, 80, post), isLive = now <= 3_000), ScrollConfig())
            assertTrue((0L..14_800L step 200).all { at(it).command == ScrollCommand.NONE })
            assertEquals(ScrollCommand.NEXT_POST, at(15_000).command)
            assertNotEquals("next post is not live", Phase.WATCHING_LIVE, at(15_400, post = 2).phase)
        }
    }

    @Test fun hiddenLengthHasALowerLimitAndNoCountdown() {
        fun at(e: AutoScrollEngine, p: Platform, t: Long) = e.process(EngineInput(t, p, true, detection = DetectionResult(ContentType.VIDEO, 80, 1)), ScrollConfig())
        for ((platform, limit) in listOf(Platform.TIKTOK to 35_000L, Platform.INSTAGRAM_REELS to 35_000L, Platform.YOUTUBE_SHORTS to 90_000L)) {
            val e = AutoScrollEngine()
            for (t in 0L until limit step 200) at(e, platform, t).let { assertEquals(ScrollCommand.NONE, it.command); assertNull(it.totalMs) }
            assertEquals(ScrollCommand.NEXT_POST, at(e, platform, limit).command)
        }
    }
}
