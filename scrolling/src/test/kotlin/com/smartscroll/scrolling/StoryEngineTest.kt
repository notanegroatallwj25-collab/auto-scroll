package com.smartscroll.scrolling

import com.smartscroll.platform.StoryObservation
import com.smartscroll.platform.StoryScreen
import org.junit.Assert.*
import org.junit.Test

class StoryEngineTest {
    private val viewer = StoryObservation(StoryScreen.VIEWER)
    private val home = StoryObservation(StoryScreen.OTHER)

    @Test fun opensWatchesAllAndFinishesOnce() {
        val e = StoryEngine()
        var open = false; var left = 5; var opens = 0; var now = 0L; var finishedAt: Long? = null
        while (now < 30_000 && finishedAt == null) {
            when (e.process(now, if (open) viewer else home.copy(openNode = 3), null).command) {
                StoryCommand.OPEN -> { opens++; open = true }
                StoryCommand.NEXT -> { assertTrue(open); if (--left == 0) open = false }
                StoryCommand.FINISH -> finishedAt = now
                StoryCommand.NONE -> Unit
            }
            now += 200
        }
        assertEquals(1, opens); assertEquals(0, left); assertTrue(finishedAt!! < 9_000)
    }

    @Test fun neverTapsUnknownScreensOrWhileTheUserIsBusy() {
        val e = StoryEngine()
        for (t in 0L..20_000L step 200) assertEquals(StoryOutput(Phase.WAITING_FOR_STORY), e.process(t, home, null))
        for (t in 20_200L..25_000L step 200) assertEquals(StoryCommand.NONE, e.process(t, viewer, t).command)
        for (t in 25_200L..30_000L step 200) assertEquals(StoryCommand.NONE, e.process(t, StoryObservation(StoryScreen.BLOCKED), null).command)
        // Leaving the app for a while is not the end of the stories.
        for (t in 30_200L..40_000L step 200) assertEquals(StoryCommand.NONE, e.process(t, null, null).command)
    }

    @Test fun stopsWhenAnAppNeverEnds() {
        val e = StoryEngine()
        val commands = (0L..1_200_000L step 200).asSequence().map { e.process(it, viewer, null).command }
        assertEquals(StoryEngine.MAX_TAPS, commands.takeWhile { it != StoryCommand.FINISH }.count { it == StoryCommand.NEXT })
    }
}
