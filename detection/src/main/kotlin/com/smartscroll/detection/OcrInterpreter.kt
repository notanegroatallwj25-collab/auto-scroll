package com.smartscroll.detection

import com.smartscroll.platform.Lexicon
import com.smartscroll.platform.PageInfo
import com.smartscroll.platform.Signal
import com.smartscroll.platform.SignalKind

/** A recognised line. [centerY] is relative to the screen, 0..1. */
data class OcrLine(val text: String, val centerY: Float)

data class OcrEvidence(val signals: List<Signal>, val page: PageInfo?, val isLive: Boolean = false)

/**
 * Text drawn inside a video can say anything, so OCR signals are deliberately weak: on their own they
 * stay below [SmartDetectionEngine.AD_THRESHOLD] and can only confirm what accessibility suggested.
 */
object OcrInterpreter {
    fun interpret(lines: List<OcrLine>): OcrEvidence {
        val signals = mutableListOf<Signal>()
        var page: PageInfo? = null
        for (line in lines) {
            val text = Lexicon.normalize(line.text)
            when {
                line.centerY > 0.55f && text in Lexicon.sponsored -> signals += Signal(SignalKind.AD, 0.65, "sponsored text (OCR)")
                line.centerY > 0.55f && text in Lexicon.adBadge -> signals += Signal(SignalKind.AD, 0.4, "ad text (OCR)")
                else -> Lexicon.exactPage(text)?.let {
                    page = page ?: it
                    signals += Signal(SignalKind.CAROUSEL, 0.6, "page counter (OCR)")
                }
            }
        }
        val texts = lines.map { Lexicon.normalize(it.text) }
        if (texts.any { it in Lexicon.viewButton } && texts.any { it in Lexicon.closeButton }) {
            signals += Signal(SignalKind.AD, 0.6, "view and close buttons (OCR)")
        }
        // Only the strongest ad clue counts, so several words inside a video cannot add up to an ad.
        val ad = signals.filter { it.kind == SignalKind.AD }.maxByOrNull { it.weight }
        return OcrEvidence((signals.filter { it.kind != SignalKind.AD } + listOfNotNull(ad)).distinctBy { it.reason }, page, texts.any(Lexicon::isLiveInvitation))
    }
}
