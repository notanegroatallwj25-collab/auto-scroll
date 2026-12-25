package com.smartscroll.platform

/** YouTube keeps readable ids; the Shorts player uses the "reel_" prefix. */
class YouTubeShortsAdapter : BasePlatformAdapter(Platform.YOUTUBE_SHORTS) {
    override val carouselIds = listOf("carousel", "image_gallery")
    override fun findFeed(s: ScreenSnapshot) = largeNode(s) { it.viewId.startsWith("reel_") }
}

/** Instagram calls Reels "clips" internally. Its home feed and messages never match. */
class InstagramReelsAdapter : BasePlatformAdapter(Platform.INSTAGRAM_REELS) {
    override val carouselIds = listOf("carousel", "media_group")
    override fun findFeed(s: ScreenSnapshot) = largeNode(s) { it.viewId.startsWith("clips_") }
}

/**
 * TikTok obfuscates resource ids on every release, so the feed is recognised by shape: a full-height
 * scrolling container with a vertical rail of at least three buttons (like, comment, share) on one edge.
 */
class TikTokAdapter : BasePlatformAdapter(Platform.TIKTOK) {
    override val carouselIds = listOf("carousel", "photo_pager", "image_pager")

    override fun findFeed(s: ScreenSnapshot): Bounds? {
        val feed = largeNode(s) { it.scrollable && it.bounds.height >= s.height * 0.65 } ?: return null
        return feed.takeIf { hasRail(s) || hasPostLayer(s) || hasLiveInvitation(s) }
    }

    /**
     * When a video ad ends, a full-screen card with "View" and "Close" replaces the button rail, and
     * TikTok exposes neither button. A viewer can also hide the rail, so this is only half a proof.
     */
    override fun extraSignals(s: ScreenSnapshot) =
        if (hasRail(s) || isLive(s)) emptyList() else listOf(Signal(SignalKind.AD, 0.6, "buttons replaced by a card"))

    /**
     * The top bar has a permanent LIVE button, and a creator who is live gets a badge on the picture in
     * the button rail of ordinary videos. Neither makes the post itself live.
     */
    override fun isLive(s: ScreenSnapshot) = hasLiveInvitation(s) || postLabels(s).any { n ->
        val x = n.bounds.centerX.toDouble() / s.width
        Lexicon.isLiveBadge(Lexicon.normalize(n.label)) && x < 0.78 && !(isRightToLeft(s) && x < 0.22)
    }

    private fun hasLiveInvitation(s: ScreenSnapshot) =
        postLabels(s).any { Lexicon.isLiveInvitation(Lexicon.normalize(it.label)) }

    private fun postLabels(s: ScreenSnapshot) =
        s.onScreen.filter { it.label.isNotBlank() && it.bounds.centerY > s.height * 0.12 && it.bounds.centerY < s.height * 0.93 }

    /** The rail sits on the left in right-to-left layouts. */
    private fun isRightToLeft(s: ScreenSnapshot) =
        s.onScreen.count { isRailItem(it, s) && it.bounds.centerX < s.width / 2 } >
            s.onScreen.count { isRailItem(it, s) && it.bounds.centerX > s.width / 2 }

    private fun hasRail(s: ScreenSnapshot) =
        s.onScreen.filter { isRailItem(it, s) }.groupBy { it.bounds.centerX > s.width / 2 }.values.any { side ->
            val ys = side.map { it.bounds.centerY }.distinct()
            ys.size >= 3 && ys.max() - ys.min() >= s.height * 0.15
        }

    /** One of TikTok's few readable ids; it exists only on feed posts. */
    private fun hasPostLayer(s: ScreenSnapshot) = largeNode(s) { it.viewId == "long_press_layout" } != null
}

object PlatformAdapters {
    private val all = listOf(TikTokAdapter(), YouTubeShortsAdapter(), InstagramReelsAdapter()).associateBy { it.platform }
    fun forPlatform(platform: Platform): PlatformAdapter = all.getValue(platform)
}
