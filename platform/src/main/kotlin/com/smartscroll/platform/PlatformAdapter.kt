package com.smartscroll.platform

/** Translates one app's UI into platform-neutral signals. Implementations are stateless. */
interface PlatformAdapter {
    val platform: Platform
    fun observe(snapshot: ScreenSnapshot): FeedObservation
}

/**
 * Shared evidence gathering. Subclasses supply only what differs per app: how to recognise the feed
 * and which resource names are meaningful. Unknown or missing ids simply produce fewer signals, so a
 * redesign lowers confidence (and pauses scrolling) rather than crashing or misfiring.
 */
abstract class BasePlatformAdapter(final override val platform: Platform) : PlatformAdapter {
    /** Resource-name fragments that identify a photo pager. */
    protected open val carouselIds: List<String> = listOf("carousel")
    /** Resource-name fragments that identify a playback position bar. */
    protected open val progressIds: List<String> = listOf("seek", "time_bar", "progress_bar")

    /** Returns the feed area, or null when this screen is not the short-video feed. */
    protected abstract fun findFeed(s: ScreenSnapshot): Bounds?

    /** Whether the post on screen is a live broadcast. */
    protected open fun isLive(s: ScreenSnapshot): Boolean = false

    /** Extra signals only this app provides. */
    protected open fun extraSignals(s: ScreenSnapshot): List<Signal> = emptyList()

    final override fun observe(snapshot: ScreenSnapshot): FeedObservation {
        val feed = findFeed(snapshot) ?: return FeedObservation(platform, isFeed = false)
        val nodes = snapshot.onScreen
        blockReason(snapshot, nodes)?.let {
            return FeedObservation(platform, isFeed = true, isBlocked = true, blockReason = it, feedBounds = feed)
        }

        val signals = extraSignals(snapshot).toMutableList()
        val identity = linkedSetOf<String>()
        var page: PageInfo? = null
        var progress: Float? = null
        val positions = linkedMapOf<String, Float>()
        var labelled = 0

        for (n in nodes) {
            val label = Lexicon.normalize(n.label)
            if (isPlaybackBar(n)) {
                // YouTube speaks the position instead of setting a range. Its changing text is not identity.
                val position = Lexicon.playbackPosition(label) ?: n.progress
                if (position != null) {
                    val name = "${n.viewId}:${n.bounds.width}"
                    positions[name + "#" + positions.keys.count { it.startsWith(name) }] = position
                    progress = progress ?: position
                    signals += Signal(SignalKind.VIDEO, 0.65, "playback bar")
                }
                continue
            }
            if (label.isNotEmpty()) {
                labelled++
                val exact = Lexicon.exactPage(label)
                val spoken = if (exact == null) Lexicon.spokenPage(label) else null
                when {
                    exact != null -> signals += Signal(SignalKind.CAROUSEL, 0.85, "page counter")
                    spoken != null -> signals += Signal(SignalKind.CAROUSEL, 0.95, "photo position label")
                    else -> {
                        inspectLabel(label, n, snapshot, signals)
                        identityToken(label, n, snapshot)?.let(identity::add)
                    }
                }
                page = page ?: exact ?: spoken
            }
            if (idTokens(n.viewId).any { it in AD_ID_TOKENS }) {
                signals += Signal(SignalKind.AD, 0.6, "ad view id")
            }
            if (isSpinner(n, snapshot)) signals += Signal(SignalKind.LOADING, 0.75, "loading spinner")
        }

        val dots = nodes.firstOrNull { isPageDots(it, nodes, snapshot) }
        if (dots != null) signals += Signal(SignalKind.CAROUSEL, 0.85, "page dots")
        val pager = nodes.firstOrNull { n ->
            carouselIds.any { it in n.viewId } && n.bounds.width > snapshot.width / 2
        } ?: dots?.let {
            // With obfuscated ids: nodes are in breadth-first order, so the last wide scroller is the innermost.
            nodes.lastOrNull { n ->
                n.scrollable && n.bounds.width > snapshot.width / 2 && n.bounds.height > snapshot.height * 0.2
            }?.takeIf { n -> nodes.count { it.scrollable && it.bounds.height > snapshot.height * 0.5 } > 1 || n.bounds != feed }
        }
        if (pager != null && (pager.scrollable || pager.columnCount > 1)) {
            signals += Signal(SignalKind.CAROUSEL, 0.8, "photo pager")
        }
        val scrollablePager = pager?.takeIf { it.canScrollForward || it.canScrollBackward }

        return FeedObservation(
            platform = platform,
            isFeed = true,
            feedBounds = feed,
            identity = identity,
            // Duplicates (text and description of the same badge) must not inflate confidence.
            signals = signals.distinctBy { it.kind to it.reason },
            page = page,
            photoCount = dots?.childCount,
            carouselNode = scrollablePager?.index,
            carouselCanAdvance = scrollablePager?.canScrollForward,
            videoProgress = progress,
            videoPositions = positions,
            labelledNodes = labelled,
            isLive = isLive(snapshot),
        )
    }

    private fun inspectLabel(label: String, n: UiNode, s: ScreenSnapshot, out: MutableList<Signal>) {
        // Badges are small; a tall node containing only this word would be content, not a label.
        val badgeSized = n.bounds.height < s.height * 0.1
        val head = label.substringBefore('·').substringBefore('•').trim()
        when {
            badgeSized && head in Lexicon.sponsored -> out += Signal(SignalKind.AD, 0.9, "sponsored label")
            badgeSized && head in Lexicon.adBadge -> out += Signal(SignalKind.AD, 0.7, "ad badge")
            badgeSized && label in Lexicon.callToAction -> out += Signal(SignalKind.AD, 0.35, "call-to-action button")
            label in Lexicon.loading -> out += Signal(SignalKind.LOADING, 0.75, "loading text")
            Lexicon.isPhotoCredit(label) -> out += Signal(SignalKind.PHOTO, 0.75, "photo description")
            badgeSized && Lexicon.isPhotoBadge(label) -> out += Signal(SignalKind.PHOTO, 0.5, "photo badge")
            Lexicon.isPlaybackHint(label) -> out += Signal(SignalKind.VIDEO, 0.5, "playback control")
        }
    }

    /** Keeps author/caption/sound; drops top tabs, bottom navigation, the action rail and counters. */
    private fun identityToken(label: String, n: UiNode, s: ScreenSnapshot): String? {
        if (n.bounds.centerY < s.height * 0.12 || n.bounds.centerY > s.height * 0.93) return null
        if (isRailItem(n, s)) return null
        return label.filterNot(Char::isDigit).trim().takeIf { t -> t.count(Char::isLetter) >= 3 }?.take(120)
    }

    /**
     * Some posts carry a reply box at the bottom, so a text field alone proves nothing. It blocks when
     * the user is in it, when it is not at the bottom (a search field), or when a comment list is open.
     */
    private fun blockReason(s: ScreenSnapshot, nodes: List<UiNode>): String? {
        val fields = nodes.filter { it.editable }
        return when {
            fields.any { it.focused } -> "typing"
            nodes.any { it.scrollable && "comment" in it.viewId && it.bounds.height > s.height * 0.3 } -> "comments"
            fields.any { it.bounds.centerY < s.height * 0.8 } -> "text field"
            fields.isNotEmpty() && nodes.any { isSheetList(it, s) } -> "list with text field"
            else -> null
        }
    }

    /** A tall vertical list that starts below the top of the screen; a photo pager has a single row. */
    private fun isSheetList(n: UiNode, s: ScreenSnapshot): Boolean {
        val isList = n.className.endsWith("RecyclerView") || n.className.endsWith("ListView") ||
            (n.scrollable && !n.className.endsWith("ViewPager"))
        val isPager = n.rowCount == 1 && n.columnCount > 1
        return isList && !isPager && n.bounds.top > s.height * 0.15 &&
            n.bounds.height > s.height * 0.25 && n.bounds.width >= s.width * 0.8
    }

    /** A thin centred row of at least two equal, tiny items low on the screen: the dots of a photo post. */
    private fun isPageDots(n: UiNode, nodes: List<UiNode>, s: ScreenSnapshot): Boolean {
        if (n.childCount !in 2..Lexicon.MAX_PAGES || n.bounds.height > s.height * 0.02) return false
        if (n.bounds.centerY < s.height * 0.5) return false
        if (kotlin.math.abs(n.bounds.centerX - s.width / 2) > s.width * 0.05) return false
        val items = nodes.filter { it.parent == n.index }
        return items.size >= 2 && items.all {
            it.bounds.width <= s.width * 0.05 && it.childCount == 0 && it.label.isEmpty() &&
                kotlin.math.abs(it.bounds.width - items[0].bounds.width) <= 2
        }
    }

    private fun isSpinner(n: UiNode, s: ScreenSnapshot) =
        n.className.endsWith("ProgressBar") && n.progress == null &&
            n.bounds.width < s.width * 0.4 &&
            n.bounds.centerX.toDouble() in s.width * 0.3..s.width * 0.7 &&
            n.bounds.centerY.toDouble() in s.height * 0.3..s.height * 0.7

    private fun isPlaybackBar(n: UiNode) =
        n.className.endsWith("SeekBar") || progressIds.any { it in n.viewId }

    protected fun isRailItem(n: UiNode, s: ScreenSnapshot): Boolean {
        val x = n.bounds.centerX.toDouble() / s.width
        val y = n.bounds.centerY.toDouble() / s.height
        return n.bounds.width < s.width * 0.3 && (x > 0.78 || x < 0.22) && y in 0.3..0.92 && n.clickable
    }

    /** Largest node whose id matches [match] and which fills at least half of the screen height. */
    protected fun largeNode(s: ScreenSnapshot, match: (UiNode) -> Boolean): Bounds? =
        s.onScreen.filter { it.bounds.height >= s.height * 0.5 && it.bounds.width >= s.width * 0.8 && match(it) }
            .maxByOrNull { it.bounds.height }?.bounds

    private fun idTokens(id: String) = if (id.isEmpty()) emptyList() else id.split('_')

    private companion object {
        // Whole tokens only, so "load_more" or "header" never match.
        val AD_ID_TOKENS = setOf("ad", "ads", "sponsored", "adchoices", "advertiser")
    }
}
