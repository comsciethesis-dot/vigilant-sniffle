package com.vedit.core.model.text.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-07: estimated caption timing from each word's share of the characters. */
class WordTimingTest {
    @Test fun estimatedTimingsAreBackToBackAndSumToTheClipLength() {
        val cases = listOf(listOf(5, 5, 6), listOf(1), listOf(3, 0, 7, 2, 9), listOf(0, 0), listOf(1, 1, 1))
        for (weights in cases) for (duration in listOf(3_000_000L, 1_000_001L, 7L, 0L)) {
            val t = EstimatedWordTiming.timings(weights, duration)
            assertEquals(weights.size, t.size)
            assertEquals(0L, t.first().startUs)
            assertEquals(duration, t.last().endUs)
            for (i in 1 until t.size) assertEquals(t[i - 1].endUs, t[i].startUs)
            assertEquals(duration, t.sumOf { it.endUs - it.startUs })
            assertTrue(t.all { it.endUs >= it.startUs })
        }
    }

    @Test fun longerWordsGetMoreTime() {
        val t = EstimatedWordTiming.timings(listOf(2, 8), 1_000_000)
        assertEquals(WordTime(0, 200_000), t[0])
        assertEquals(WordTime(200_000, 1_000_000), t[1])
    }

    @Test fun captionsSpreadWordsOverTheWholeDurationAndInRevealsWithinItsLength() {
        val pieces = TextPieces.monospace("one two three four", PieceUnit.LETTER)
        val words = pieces.words.size
        val dur = 4_000_000L
        val cap = TextAnimation(captionId = "cap.word_by_word")
        // At 90 % of the clip the last word is not shown yet only if captions were squeezed: it must be shown.
        val late = TextAnimator.evaluate(cap, pieces, (dur * 0.99).toLong(), dur, seed = 1)
        val early = TextAnimator.evaluate(cap, pieces, (dur * 0.05).toLong(), dur, seed = 1)
        fun visibleWords(f: AnimFrame) = f.pieces.filter { !it.piece.blank && it.opacity > 0.5 }.map { it.piece.word }.toSet().size
        assertEquals(words, visibleWords(late))
        assertTrue(visibleWords(early) < words)
        // The In version is complete once its In length has passed.
        val inAnim = TextAnimation(inId = "in.word_by_word", inUs = 500_000)
        assertTrue(TextAnimator.evaluate(inAnim, pieces, 500_000, dur, seed = 1).normal)
        assertTrue(!TextAnimator.evaluate(inAnim, pieces, 200_000, dur, seed = 1).normal)
    }
}
