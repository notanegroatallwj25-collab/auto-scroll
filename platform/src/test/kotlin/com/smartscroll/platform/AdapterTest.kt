package com.smartscroll.platform

import org.junit.Assert.*
import org.junit.Test

class AdapterTest {
    private val w = 1080
    private val h = 2400
    private var next = 0
    private fun node(l: Int, t: Int, r: Int, b: Int, f: (UiNode) -> UiNode = { it }) = f(UiNode(next++, Bounds(l, t, r, b)))
    private fun snap(vararg n: UiNode) = ScreenSnapshot("x", w, h, n.toList())

    private fun feed(id: String) = node(0, 0, w, 2200) { it.copy(viewId = id, scrollable = true) }
    private fun label(text: String, y: Int = 1900) = node(40, y, 700, y + 50) { it.copy(text = text) }
    private fun rail(count: Int = 4) =
        Array(count) { i -> node(930, 1100 + i * 180, 1060, 1230 + i * 180) { it.copy(description = "Action $i", clickable = true) } }

    @Test fun packagesMapToPlatforms() {
        assertEquals(Platform.TIKTOK, Platform.fromPackage("com.ss.android.ugc.trill"))
        assertNull(Platform.fromPackage("com.whatsapp"))
        assertNull(Platform.fromPackage(null))
    }

    @Test fun readableIdsIdentifyTheFeed() {
        assertTrue(YouTubeShortsAdapter().observe(snap(feed("reel_recycler"))).isFeed)
        assertTrue(InstagramReelsAdapter().observe(snap(feed("clips_viewer_view_pager"))).isFeed)
        assertFalse(YouTubeShortsAdapter().observe(snap(feed("results"))).isFeed)
        assertFalse(InstagramReelsAdapter().observe(snap(feed("direct_thread_list"))).isFeed)
        // A Shorts shelf on the YouTube home page is not the player.
        assertFalse(YouTubeShortsAdapter().observe(snap(node(0, 500, w, 900) { it.copy(viewId = "reel_shelf") })).isFeed)
    }

    @Test fun tikTokFeedNeedsAButtonRail() {
        assertTrue(TikTokAdapter().observe(snap(feed("abc"), *rail())).isFeed)
        assertFalse(TikTokAdapter().observe(snap(feed("abc"))).isFeed)
        assertFalse(TikTokAdapter().observe(snap(feed("abc"), *rail(2))).isFeed)
    }

    @Test fun emptyTreeIsHandled() = Platform.entries.forEach {
        assertFalse(PlatformAdapters.forPlatform(it).observe(snap()).isFeed)
    }

    @Test fun textFieldBlocksScrolling() {
        val o = InstagramReelsAdapter().observe(snap(feed("clips_x"), node(0, 2000, w, 2100) { it.copy(editable = true, focused = true) }))
        assertTrue(o.isBlocked)
    }

    @Test fun sponsoredLabelsInSeveralLanguages() {
        for (text in listOf("Sponsored", "مُموَّل", "ممول", "Sponsorisé", "Patrocinado", "Sponsored · Learn more", "Sponsorlu")) {
            val o = InstagramReelsAdapter().observe(snap(feed("clips_x"), label(text)))
            assertTrue(text, o.signals.confidence(SignalKind.AD) >= 80)
        }
    }

    @Test fun captionsAboutAdsAreNotAds() {
        for (text in listOf("My favourite sponsored athletes", "#ad #fashion", "download the recipe", "Add to cart", "Adele")) {
            val o = InstagramReelsAdapter().observe(snap(feed("clips_x"), label(text)))
            assertEquals(text, 0, o.signals.confidence(SignalKind.AD))
        }
        val o = InstagramReelsAdapter().observe(snap(feed("clips_x"), node(0, 0, 90, 90) { it.copy(viewId = "load_header") }))
        assertEquals(0, o.signals.confidence(SignalKind.AD))
    }

    @Test fun bareAdBadgeNeedsASecondClue() {
        val badge = InstagramReelsAdapter().observe(snap(feed("clips_x"), label("Ad")))
        assertTrue(badge.signals.confidence(SignalKind.AD) < 80)
        val both = InstagramReelsAdapter().observe(snap(feed("clips_x"), label("Ad"), label("Shop now", 2000)))
        assertTrue(both.signals.confidence(SignalKind.AD) >= 80)
    }

    @Test fun pageCounters() {
        fun page(t: String) = InstagramReelsAdapter().observe(snap(feed("clips_x"), label(t))).page
        assertEquals(PageInfo(2, 7), page("2/7"))
        assertEquals(PageInfo(2, 7), page("٢/٧"))
        assertEquals(PageInfo(1, 5), page("Photo 1 of 5 by someone"))
        assertEquals(PageInfo(3, 4), page("صورة 3 من 4"))
        assertNull(page("24/7"))
        assertNull(page("9/11 documentary"))
        assertNull(page("Part 1 of 5"))
        assertNull(page("7/2"))
    }

    @Test fun youTubeSpokenPosition() {
        fun pos(t: String) = Lexicon.playbackPosition(Lexicon.normalize(t))
        assertEquals(135f / 157, pos("2 minutes 15 seconds of 2 minutes 37 seconds")!!, 0.001f)
        assertEquals(0.5f, pos("٠ دقيقة ١٥ ثانية من ٠ دقيقة ٣٠ ثانية")!!, 0.001f)
        assertEquals(0.5f, pos("0:15 / 0:30")!!, 0.001f)
        assertNull(pos("15 seconds of 1 minute 30 seconds")); assertNull(pos("Video progress"))
        // As seen on YouTube 21.51: no range, only a description.
        val bar = node(0, 2311, w, 2400) { it.copy(className = "android.widget.SeekBar", description = "0 minutes 3 seconds of 0 minutes 30 seconds") }
        val o = YouTubeShortsAdapter().observe(snap(feed("reel_recycler"), label("author"), bar))
        assertEquals(0.1f, o.videoProgress!!, 0.001f)
        assertEquals(setOf("author"), o.identity)
    }

    /** As seen on TikTok 48.3: obfuscated ids, a "Photo" badge, dots of which most are clipped, no counter. */
    @Test fun tikTokCarouselIsFoundByItsDots() {
        next = 0
        val outer = feed("viewpager")
        val pager = node(0, 102, w, 2200) { it.copy(scrollable = true, canScrollForward = true) }
        val strip = node(400, 1880, 680, 1900) { it.copy(childCount = 17) }
        val dots = Array(7) { i -> node(400 + i * 40, 1880, 420 + i * 40, 1900) { it.copy(parent = strip.index) } }
        val s = snap(outer, pager, strip, *dots, label("Photo"), *rail())
        val o = TikTokAdapter().observe(s)
        assertEquals(17, o.photoCount); assertEquals(pager.index, o.carouselNode); assertEquals(true, o.carouselCanAdvance)
        assertTrue(o.signals.confidence(SignalKind.CAROUSEL) >= 80)
        next = 0
        val single = TikTokAdapter().observe(snap(feed("viewpager"), label("Photo"), *rail()))
        assertNull(single.photoCount); assertEquals(0, single.signals.confidence(SignalKind.CAROUSEL))
    }

    /** As seen on TikTok 48.3 when a video ad has ended. */
    @Test fun tikTokAdEndCardIsStillTheFeedButNotYetAnAd() {
        val layer = node(0, 0, w, 2300) { it.copy(viewId = "long_press_layout", description = "Video", clickable = true) }
        val o = TikTokAdapter().observe(snap(feed("viewpager"), layer))
        assertTrue(o.isFeed); assertEquals(60, o.signals.confidence(SignalKind.AD))
        assertEquals(0, TikTokAdapter().observe(snap(feed("viewpager"), layer, *rail())).signals.confidence(SignalKind.AD))
    }

    @Test fun tikTokLivePosts() {
        fun live(vararg n: UiNode) = TikTokAdapter().observe(snap(feed("viewpager"), *n))
        for (t in listOf("Tap to watch LIVE", "LIVE now", "انقر لمشاهدة البث المباشر")) {
            val o = live(label(t, 1200)) // live previews may have no button rail
            assertTrue(t, o.isFeed && o.isLive); assertEquals(0, o.signals.confidence(SignalKind.AD))
        }
        assertTrue(live(label("LIVE", 1800), *rail()).isLive)
        val topButton = node(40, 130, 130, 220) { it.copy(description = "LIVE", clickable = true) }
        val avatarBadge = node(940, 1200, 1050, 1230) { it.copy(text = "LIVE") }
        assertFalse(live(topButton, avatarBadge, label("live from the stadium"), *rail()).isLive)
        assertFalse(InstagramReelsAdapter().observe(snap(feed("clips_x"), label("LIVE"))).isLive)
    }

    /** TikTok posts with a reply box used to stop scrolling until the user moved on. */
    @Test fun replyBoxOnAPostDoesNotBlock() {
        val box = node(40, 2250, 800, 2340) { it.copy(editable = true) }
        fun blocked(vararg n: UiNode) = TikTokAdapter().observe(snap(feed("abc"), *rail(), *n)).also { assertTrue(it.isFeed) }.isBlocked
        val photos = node(0, 500, w, 1700) { it.copy(className = "x.RecyclerView", scrollable = true, rowCount = 1, columnCount = 4) }
        assertFalse(blocked(box)); assertFalse(blocked(box, photos))
        assertTrue(blocked(box.copy(focused = true)))
        // Reading comments: also when the list is too short to scroll.
        assertTrue(blocked(box, node(0, 900, w, 2200) { it.copy(className = "x.RecyclerView") }))
        assertTrue(blocked(node(40, 700, 1000, 800) { it.copy(editable = true) }))
    }

    @Test fun storyViewersAreRecognised() {
        fun ig(vararg n: UiNode) = StoryAdapter.observe(Platform.INSTAGRAM_REELS, snap(*n))
        val root = node(0, 0, w, h) { it.copy(viewId = "reel_viewer_root") }
        val reply = node(40, 2250, 800, 2340) { it.copy(editable = true) }
        assertEquals(StoryScreen.VIEWER, ig(root, reply).screen)
        assertEquals(StoryScreen.BLOCKED, ig(root, reply.copy(focused = true)).screen)
        assertTrue(ig(root, node(700, 100, 1000, 150) { it.copy(viewId = "reel_viewer_title") }).mirrored)

        fun circle(x: Int, text: String) = node(x, 200, x + 200, 400) { it.copy(description = text, clickable = true) }
        val seen = circle(250, "ana's story, 1 of 3, Seen"); val new = circle(500, "bo's story, 2 of 3, Unseen")
        val home = ig(circle(0, "Your story, unseen"), seen, new)
        assertEquals(StoryScreen.OTHER, home.screen); assertEquals(new.index, home.openNode)
        assertNull(ig(seen).openNode)
    }

    @Test fun tikTokStoriesNeedBarAndReplyBox() {
        fun screen(vararg n: UiNode) = StoryAdapter.observe(Platform.TIKTOK, snap(*n)).screen
        val bar = node(20, 100, 1060, 110)
        val parts = Array(3) { i -> node(20 + i * 350, 100, 360 + i * 350, 106) { it.copy(parent = bar.index) } }
        val reply = label("Send message", 2250)
        assertEquals(StoryScreen.VIEWER, screen(bar, *parts, reply))
        assertEquals(StoryScreen.OTHER, screen(bar, *parts))
        assertEquals(StoryScreen.OTHER, screen(feed("abc"), reply, *rail()))
    }

    @Test fun preloadedNeighbourIsIgnored() {
        val below = node(40, 2500, 700, 2560) { it.copy(text = "Sponsored") }
        val o = InstagramReelsAdapter().observe(snap(feed("clips_x"), label("author"), below))
        assertEquals(setOf("author"), o.identity)
        assertEquals(0, o.signals.confidence(SignalKind.AD))
    }
}
