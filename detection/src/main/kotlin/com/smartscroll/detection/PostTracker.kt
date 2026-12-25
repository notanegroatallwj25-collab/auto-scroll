package com.smartscroll.detection

/**
 * Decides when a different post is on screen by comparing its identifying labels over time.
 * Labels seen on several posts in a row are learned as interface text and ignored.
 */
class PostTracker {
    var postId = 0L
        private set
    /** True while the labels disagree with the current post but the change is not confirmed yet. */
    var isChanging = false
        private set

    private var stored: Set<String> = emptySet()
    private val seenOnPosts = HashMap<String, Int>()

    /** [feedMoved]: the feed scrolled a moment ago, so even a partial change of labels means a new post. */
    fun update(identity: Set<String>, feedMoved: Boolean = false): Long {
        if (postId == 0L) {
            postId = 1
            stored = identity
            return postId
        }
        // No labels: loading, or the app hid them. Absence of evidence is not a new post.
        if (identity.isEmpty()) return postId
        if (stored.isEmpty()) {
            stored = identity
            isChanging = false
            return postId
        }
        if (isSamePost(identity, feedMoved)) {
            isChanging = false
            if (stored.size < MAX_LABELS) stored = stored + identity
        } else if (!isChanging) {
            isChanging = true // wait for a second look; the pager may be mid-animation
        } else {
            startNewPost()
            stored = identity
        }
        return postId
    }

    /** The feed moved although the labels look alike: whatever they share is interface text. */
    fun startNewPost() {
        learnInterfaceText()
        postId++
        stored = emptySet()
        isChanging = false
    }

    fun reset() {
        // postId keeps increasing so a consumer can never mistake a new session for the old post.
        postId++
        stored = emptySet()
        isChanging = false
    }

    private fun isSamePost(identity: Set<String>, feedMoved: Boolean): Boolean {
        fun content(s: Set<String>) = s.filterTo(HashSet()) { (seenOnPosts[it] ?: 0) < INTERFACE_AFTER }.ifEmpty { s }
        val a = content(stored)
        val b = content(identity)
        // Containment instead of Jaccard: captions and sounds may load after the author does.
        // Strictly more than half, so two posts sharing only their author stay distinct.
        val shared = a.count(b::contains)
        val smaller = minOf(a.size, b.size)
        return if (feedMoved) shared == smaller else shared > smaller * 0.5
    }

    private fun learnInterfaceText() {
        if (seenOnPosts.size > 600) seenOnPosts.clear()
        stored.forEach { seenOnPosts.merge(it, 1, Int::plus) }
    }

    private companion object {
        const val INTERFACE_AFTER = 3
        const val MAX_LABELS = 40
    }
}
