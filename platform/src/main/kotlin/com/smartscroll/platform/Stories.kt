package com.smartscroll.platform

enum class StoryScreen { VIEWER, BLOCKED, OTHER }

data class StoryObservation(
    val screen: StoryScreen,
    /** Snapshot index of an unseen story that can be opened from here. */
    val openNode: Int? = null,
    /** Right-to-left layouts put "next" on the left. */
    val mirrored: Boolean = false,
)

/** Recognises full-screen story viewers. Anything uncertain is [StoryScreen.OTHER], which is never tapped. */
object StoryAdapter {
    val platforms = listOf(Platform.INSTAGRAM_REELS, Platform.TIKTOK)

    private val replyHint = listOf(
        "Send message", "Send a message", "Message", "Reply", "Add comment", "Add a comment",
        "إرسال رسالة", "أرسل رسالة", "إضافة تعليق", "أضف تعليق", "رد",
    ).map(Lexicon::normalize)

    fun observe(platform: Platform, s: ScreenSnapshot): StoryObservation {
        val viewer = when (platform) {
            Platform.INSTAGRAM_REELS -> s.onScreen.any { it.viewId.startsWith("reel_viewer") && isLarge(it, s) }
            Platform.TIKTOK -> isTikTokViewer(s)
            Platform.YOUTUBE_SHORTS -> false
        }
        if (!viewer) {
            return StoryObservation(StoryScreen.OTHER, if (platform == Platform.INSTAGRAM_REELS) unseenStory(s) else null)
        }
        // The reply box is always there; it matters only once the user is writing in it.
        if (s.nodes.any { it.editable && it.focused }) return StoryObservation(StoryScreen.BLOCKED)
        val name = s.onScreen.firstOrNull { it.viewId == "reel_viewer_title" }
        return StoryObservation(StoryScreen.VIEWER, mirrored = name != null && name.bounds.left > s.width / 2)
    }

    private fun isLarge(n: UiNode, s: ScreenSnapshot) =
        n.bounds.height >= s.height * 0.5 && n.bounds.width >= s.width * 0.8

    /** TikTok obfuscates ids, so accept a story id, or a segmented bar at the top together with a reply box. */
    private fun isTikTokViewer(s: ScreenSnapshot): Boolean {
        if (s.onScreen.any { n -> isLarge(n, s) && n.viewId.split('_').any { it == "story" || it == "stories" } }) return true
        val hasReply = s.onScreen.any { n ->
            val label = Lexicon.normalize(n.label)
            n.bounds.centerY > s.height * 0.85 && (n.editable || replyHint.any { label == it || label.startsWith("$it.") })
        }
        return hasReply && s.onScreen.any { isSegmentBar(it, s) }
    }

    private fun isSegmentBar(n: UiNode, s: ScreenSnapshot): Boolean {
        if (n.bounds.centerY > s.height * 0.12 || n.bounds.width < s.width * 0.8 || n.bounds.height > s.height * 0.02) return false
        val parts = s.onScreen.filter { it.parent == n.index }
        return parts.size >= 2 && parts.all {
            it.label.isEmpty() && it.bounds.height <= s.height * 0.01 &&
                kotlin.math.abs(it.bounds.width - parts[0].bounds.width) <= 3
        }
    }

    /** Instagram describes the circles as "name's story, 2 of 15, Unseen". */
    private fun unseenStory(s: ScreenSnapshot): Int? = s.onScreen
        .filter { n ->
            val label = Lexicon.normalize(n.description)
            n.bounds.centerY < s.height * 0.4 && "story" in label && !label.startsWith("your story") &&
                ("unseen" in label || "not seen" in label)
        }
        .minByOrNull { it.bounds.left }?.index
}
