package com.smartscroll.scrolling

import com.smartscroll.platform.StoryObservation
import com.smartscroll.platform.StoryScreen

enum class StoryCommand { NONE, OPEN, NEXT, FINISH }

data class StoryOutput(val phase: Phase, val command: StoryCommand = StoryCommand.NONE)

/** Taps through stories until the viewer closes by itself, which is how both apps end the last story. */
class StoryEngine {
    private var actedAt = 0L
    private var seenAt: Long? = null
    private var goneAt: Long? = null
    private var opened = 0
    private var taps = 0

    fun reset() {
        actedAt = 0
        seenAt = null
        goneAt = null
        opened = 0
        taps = 0
    }

    /** [story] is null while another app, or nothing readable, is on screen. */
    fun process(nowMs: Long, story: StoryObservation?, lastTouchMs: Long?): StoryOutput {
        if (story == null) {
            goneAt = null
            return StoryOutput(Phase.WAITING_FOR_APP)
        }
        if (story.screen == StoryScreen.BLOCKED || (lastTouchMs != null && nowMs - lastTouchMs < TOUCH_PAUSE_MS)) {
            goneAt = null
            actedAt = nowMs
            return StoryOutput(Phase.USER_ACTIVE)
        }
        if (story.screen == StoryScreen.VIEWER) {
            goneAt = null
            if (seenAt == null) {
                seenAt = nowMs
                actedAt = nowMs
            }
            if (nowMs - actedAt < STORY_MS) return StoryOutput(Phase.WATCHING_STORIES)
            // Guards against tapping forever if an app stops responding or goes backwards.
            if (taps >= MAX_TAPS) return StoryOutput(Phase.WATCHING_STORIES, StoryCommand.FINISH)
            taps++
            actedAt = nowMs
            return StoryOutput(Phase.WATCHING_STORIES, StoryCommand.NEXT)
        }
        if (seenAt != null) {
            val gone = goneAt ?: nowMs.also { goneAt = it }
            return StoryOutput(Phase.WATCHING_STORIES, if (nowMs - gone >= GONE_MS) StoryCommand.FINISH else StoryCommand.NONE)
        }
        if (story.openNode != null && opened < MAX_OPENS && (opened == 0 || nowMs - actedAt >= OPEN_WAIT_MS)) {
            opened++
            actedAt = nowMs
            return StoryOutput(Phase.WAITING_FOR_STORY, StoryCommand.OPEN)
        }
        return StoryOutput(Phase.WAITING_FOR_STORY)
    }

    companion object {
        /** Long enough for a story to appear and count as seen. */
        const val STORY_MS = 1_000L
        const val MAX_TAPS = 1_000
        private const val GONE_MS = 2_000L
        private const val TOUCH_PAUSE_MS = 2_000L
        private const val OPEN_WAIT_MS = 5_000L
        private const val MAX_OPENS = 2
    }
}
