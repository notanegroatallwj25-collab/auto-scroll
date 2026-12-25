package com.smartscroll.detection

import com.smartscroll.platform.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class DetectionTest {
    private fun obs(vararg s: Signal, id: String = "author", progress: Float? = null) =
        FeedObservation(Platform.TIKTOK, true, identity = setOf(id), signals = s.toList(), videoProgress = progress)
    private val still = VisualEvidence(5, 2000, 0f, 0, false)
    private val moving = VisualEvidence(5, 2000, 1f, 0, false)
    private fun engine() = SmartDetectionEngine().apply { evaluate(obs()) } // first look

    @Test fun noEvidenceIsUnknown() = assertEquals(ContentType.UNKNOWN, engine().evaluate(obs()).type)
    @Test fun stillPictureIsPhoto() = assertEquals(ContentType.SINGLE_IMAGE, engine().evaluate(obs(), still).type)
    @Test fun movingPictureIsVideo() = assertEquals(ContentType.VIDEO, engine().evaluate(obs(), moving).type)

    @Test fun pausedVideoIsNeverAPhoto() {
        val e = engine()
        e.evaluate(obs(), moving)
        assertEquals(ContentType.VIDEO, e.evaluate(obs(), still).type)
        // Playback bar but no motion: contradictory, so hold.
        val bar = Signal(SignalKind.VIDEO, 0.65, "playback bar")
        assertEquals(ContentType.UNKNOWN, engine().evaluate(obs(bar, progress = 0.3f), still).type)
    }

    @Test fun stillImageVideoIsVideoWhenPlaybackAdvances() {
        val e = engine()
        val bar = Signal(SignalKind.VIDEO, 0.65, "playback bar")
        e.evaluate(obs(bar, progress = 0.1f), still)
        assertEquals(ContentType.VIDEO, e.evaluate(obs(bar, progress = 0.2f), still).type)
    }

    @Test fun carouselStaysACarouselAfterCounterFades() {
        val e = engine()
        e.evaluate(obs(Signal(SignalKind.CAROUSEL, 0.85, "page counter")), still)
        val r = e.evaluate(obs(), still)
        assertEquals(ContentType.MULTI_IMAGE, r.type)
        assertEquals(85, r.confidence)
    }

    @Test fun adKeepsUnderlyingMedia() {
        val r = engine().evaluate(obs(Signal(SignalKind.AD, 0.9, "sponsored label")), moving)
        assertEquals(ContentType.ADVERTISEMENT, r.type)
        assertEquals(ContentType.VIDEO, r.mediaType)
    }

    @Test fun ocrAloneNeverMakesAnAd() {
        val ocr = OcrInterpreter.interpret(listOf(OcrLine("Sponsored", 0.8f), OcrLine("Ad", 0.9f), OcrLine("View", 0.6f), OcrLine("Close", 0.7f)))
        assertTrue(ocr.signals.confidence(SignalKind.AD) < SmartDetectionEngine.AD_THRESHOLD)
        assertNotEquals(ContentType.ADVERTISEMENT, engine().evaluate(obs(), still, ocr).type)
    }

    @Test fun adEndCardNeedsBothClues() {
        val card = Signal(SignalKind.AD, 0.6, "buttons replaced by a card")
        val ocr = OcrInterpreter.interpret(listOf(OcrLine("View", 0.55f), OcrLine("Close", 0.61f)))
        assertEquals(ContentType.ADVERTISEMENT, engine().evaluate(obs(card), still, ocr).type)
        assertNotEquals(ContentType.ADVERTISEMENT, engine().evaluate(obs(card), still).type)
    }

    @Test fun badgedPhotoWithMusicBarIsAPhoto() {
        val e = engine()
        val s = arrayOf(Signal(SignalKind.PHOTO, 0.5, "photo badge"), Signal(SignalKind.VIDEO, 0.65, "playback bar"))
        e.evaluate(obs(*s, progress = 0.1f), still)
        assertEquals(ContentType.SINGLE_IMAGE, e.evaluate(obs(*s, progress = 0.2f), still).type)
    }

    @Test fun spinnerIsLoadingUnlessPlaying() {
        val spin = Signal(SignalKind.LOADING, 0.75, "loading spinner")
        assertEquals(ContentType.LOADING, engine().evaluate(obs(spin), still).type)
        assertEquals(ContentType.VIDEO, engine().evaluate(obs(spin), moving).type)
    }

    @Test fun trackerNeedsConfirmationAndToleratesLateLabels() {
        val t = PostTracker()
        assertEquals(1, t.update(setOf("ann")))
        assertEquals(1, t.update(setOf("ann", "caption one", "sound one")))
        assertEquals(1, t.update(emptySet()))
        assertEquals(1, t.update(setOf("bob", "caption two")))
        assertTrue(t.isChanging)
        assertEquals(2, t.update(setOf("bob", "caption two")))
        // Same author, different post.
        t.update(setOf("bob", "caption three", "sound x")); assertEquals(3, t.update(setOf("bob", "caption three", "sound x")))
    }

    @Test fun trackerLearnsInterfaceText() {
        val t = PostTracker()
        val ui = setOf("see translation", "original audio", "add comment")
        fun show(p: String): Long { t.update(ui + p + "$p cap"  + "$p more" + "$p s"); return t.update(ui + p + "$p cap" + "$p more" + "$p s") }
        show("a"); show("b"); show("c"); show("d")
        t.update(ui + "e"); val e = t.update(ui + "e")
        t.update(ui + "f"); assertEquals(e + 1, t.update(ui + "f"))
    }

    /** TikTok shows the same interface labels on every post. */
    @Test fun movementRevealsPostsThatShareLabels() {
        val ui = setOf("see translation", "original audio", "photo", "search")
        val t = PostTracker()
        t.update(ui + "ann"); t.update(ui + "bob")
        assertEquals("not without movement", 1, t.update(ui + "bob"))
        val m = PostTracker()
        m.update(ui + "ann"); m.update(ui + "bob", feedMoved = true)
        assertEquals(2, m.update(ui + "bob", feedMoved = true))
        assertEquals("late labels", 2, m.update(ui + "bob" + "caption", feedMoved = true))
    }

    @Test fun acceptedScrollDropsTheOldPostsHistory() {
        val e = engine()
        e.evaluate(obs(), moving)
        e.startNewPost()
        e.evaluate(obs())
        assertEquals(ContentType.SINGLE_IMAGE, e.evaluate(obs(), still).type)
    }

    private fun frame(seed: Int) = Random(seed).let { r -> LumaFrame(48, 96, IntArray(48 * 96) { r.nextInt(256) }) }

    @Test fun motionAnalyzerSeparatesStillAndMoving() {
        val m = MotionAnalyzer()
        var v = m.add(frame(1), 0)
        repeat(5) { v = m.add(frame(1), 400L * (it + 1)) }
        assertEquals(0f, v.movement); assertEquals(5, v.intervals); assertEquals(2000L, v.spanMs)
        m.reset()
        repeat(6) { v = m.add(frame(it), 400L * it) }
        assertEquals(1f, v.movement)
        assertTrue(m.add(LumaFrame(48, 96, IntArray(48 * 96)), 9000).isBlank)
    }

    /** A smooth synthetic video: blobs drifting on incommensurate paths, sampled about once per second. */
    private fun scene(tMs: Long) = LumaFrame(48, 96, IntArray(48 * 96) { i ->
        val x = i % 48; val y = i / 48; val t = tMs / 1000.0
        val v = kotlin.math.sin(x * 0.15 + t * 0.9) + kotlin.math.cos(y * 0.09 - t * 0.53) + kotlin.math.sin((x + y) * 0.05 + t * t * 0.07)
        (128 + 40 * v).toInt().coerceIn(0, 255)
    })

    @Test fun loopIsNoticedSoonAfterTheRestart() {
        for (length in listOf(6_300L, 11_700L, 24_400L)) {
            val d = LoopDetector()
            var t = 700L
            while (t < 60_000 && !d.add(scene(t % length), t)) t += 1_070
            assertTrue("length $length found at $t", t in length..length + 7_000)
        }
    }

    @Test fun smoothPicturesShowARestartWithinSeconds() {
        for (length in listOf(4_300L, 7_130L, 14_270L, 29_900L)) {
            val d = RestartDetector()
            var t = 700L
            var found: Long? = null
            while (t < 60_000 && found == null) { found = d.add(scene(t % length)); t += RestartDetector.STEP_MS }
            assertTrue("length $length seen at $t", t in length..length + 4_500)
            assertEquals(length.toFloat(), found!!.toFloat(), 130f)
        }
    }

    @Test fun smoothPicturesGiveNoFalseRestart() {
        val moving = RestartDetector(); val still = RestartDetector()
        for (t in 700L..60_000L step RestartDetector.STEP_MS) {
            assertNull(moving.add(scene(t))); assertNull(still.add(scene(1)))
        }
    }

    /** The same two backgrounds return, but the person in front never moves the same way twice. */
    @Test fun talkingPersonIsNotARestart() {
        fun picture(seed: Int, t: Long): LumaFrame {
            val r = kotlin.random.Random(seed)
            fun sway() = (0 until 5).sumOf { r.nextDouble(0.5, 3.0) * kotlin.math.sin(r.nextDouble(0.8, 5.0) * t / 1000 + r.nextDouble(6.3)) }
            val cx = 24 + sway(); val cy = 43 + sway() / 2
            val background = scene(if (t / 4_000 % 2 == 0L) 1_000L + seed else 25_000L + seed)
            return LumaFrame(48, 96, background.luma.copyOf().also { l ->
                for (y in 25 until 62) for (x in 8 until 40) {
                    val dx = (x - cx) / 8; val dy = (y - cy) / 16
                    if (dx * dx + dy * dy < 1) l[y * 48 + x] = 240
                }
            })
        }
        var early = 0
        for (seed in 1..40) {
            val long = RestartDetector()
            if ((700L..32_000L step RestartDetector.STEP_MS).any { long.add(picture(seed, it)) != null }) early++
            val short = RestartDetector()
            val seen = (700L..40_000L step RestartDetector.STEP_MS).firstOrNull { short.add(picture(seed, it % 9_410)) != null }
            assertTrue("seed $seed seen at $seen", seen != null && seen < 9_410 + 6_000)
            if (seen!! < 9_410) early++
        }
        assertTrue("$early of 80 left too early", early <= 2)
    }

    /** An interview that keeps cutting back to the same still shot has not started over. */
    @Test fun returningShotIsNotALoop() {
        val d = LoopDetector()
        val cuts = listOf(0L, 9_000L, 13_000L, 22_000L, 25_000L, 34_000L)
        assertTrue((700L..34_000L step 1_070).none { t ->
            val shot = cuts.indexOfLast { it <= t }
            d.add(scene(if (shot % 2 == 0) 1_000 else 20_000L + shot * 7_000 + t % 9_000), t)
        })
    }

    @Test fun frozenPositionIsDropped() {
        val p = LiveProgress()
        // "unused" is what TikTok showed on two different posts.
        fun at(video: Float, t: Long) = p.filter(mapOf("unused" to 0.7399f, "video" to video), t)
        assertNull(at(0.10f, 0)); assertEquals(0.12f, at(0.12f, 1_000))
        assertEquals(0.12f, at(0.12f, 2_000)); assertNull(at(0.12f, 3_400))
        assertEquals(0.5f, at(0.5f, 9_000)); p.reset(); assertNull(at(0.6f, 9_200))
    }

    @Test fun noFalseLoops() {
        val d = LoopDetector()
        assertTrue((700L..50_000L step 1_070).none { d.add(scene(it), it) })
        val s = LoopDetector()
        assertTrue("static", (700L..50_000L step 1_070).none { s.add(scene(1), it) })
    }

    @Test fun maskedOverlayDoesNotCountAsMotion() {
        val a = IntArray(48 * 96) { it % 200 }
        val b = a.copyOf().also { for (y in 20 until 30) for (x in 8 until 30) it[y * 48 + x] = 255 }
        val area = Bounds(8 * 22, 20 * 25, 30 * 23, 30 * 25)
        val m = MotionAnalyzer()
        m.add(LumaFrame(48, 96, a).mask(area, 1080, 2400), 0)
        assertEquals(0f, m.add(LumaFrame(48, 96, b).mask(area, 1080, 2400), 400).movement)
    }
}
