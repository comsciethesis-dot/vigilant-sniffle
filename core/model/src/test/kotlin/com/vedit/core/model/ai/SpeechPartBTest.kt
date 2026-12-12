package com.vedit.core.model.ai

import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.add
import com.vedit.core.model.timeline.assertSpans
import com.vedit.core.model.timeline.clipsOn
import com.vedit.core.model.timeline.fm25
import com.vedit.core.model.timeline.ok
import com.vedit.core.model.timeline.valid
import com.vedit.core.model.timeline.videoWithSound
import com.vedit.core.model.timeline.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-03 words and captions, AI-04 pauses and their cut. */
class SpeechPartBTest {
    @Test
    fun tokensBecomeWordsWithTimes() {
        // sentencepiece style
        val w = SpeechText.words(listOf("▁HE", "LLO", "▁WOR", "LD", "."), listOf(0.0f, 0.2f, 0.5f, 0.7f, 0.9f), 1_000_000, 2_000_000)
        assertEquals(listOf("HELLO", "WORLD."), w.map { it.text })
        assertEquals(1_000_000L, w[0].startUs)
        assertEquals(1_500_000L, w[0].endUs)
        assertEquals(2_000_000L, w[1].endUs)
        // Whisper style, with a special token
        val x = SpeechText.words(listOf("<|en|>", " Hi", ",", " there"), listOf(0f, 0f, 0.3f, 0.4f), 0, 1_000_000)
        assertEquals(listOf("Hi,", "there"), x.map { it.text })
        // CJK: every character is a word, joined without spaces.
        val c = SpeechText.words(listOf("你", "好"), listOf(0f, 0.3f), 0, 600_000)
        assertEquals(2, c.size)
        assertEquals("你好", SpeechText.joinWords(c.map { it.text }))
        assertTrue(SpeechText.words(listOf("a"), emptyList(), 0, 1).isEmpty())
    }

    @Test
    fun longSegmentsAreCutIntoReadableCaptions() {
        val text = "this is a fairly long sentence that keeps going. and then another one starts right here for a while"
        val cues = SpeechText.cues(listOf(RecognizedSegment(0, 8_000_000, text)))
        assertTrue(cues.size >= 3)
        cues.forEach { assertTrue(it.text, it.text.length <= SpeechText.MAX_CHARS); assertTrue(it.endUs - it.startUs <= SpeechText.MAX_CUE_US) }
        assertEquals(text, cues.joinToString(" ") { it.text })
        assertEquals(8_000_000L, cues.last().endUs)
        // Cues follow each other.
        cues.zipWithNext().forEach { (a, b) -> assertTrue(a.endUs <= b.startUs) }
        assertTrue(SpeechText.cues(listOf(RecognizedSegment(0, 1, "  "))).isEmpty())
    }

    @Test
    fun pausesKeepAMarginNextToSpeech() {
        val speech = listOf(SourceSpan(1_000_000, 2_000_000), SourceSpan(2_100_000, 3_000_000), SourceSpan(5_000_000, 6_000_000))
        val g = Silences.gaps(speech, 0, 8_000_000)
        assertEquals(listOf(SourceSpan(0, 850_000), SourceSpan(3_150_000, 4_850_000), SourceSpan(6_150_000, 8_000_000)), g)
        // A short pause is not suggested.
        assertTrue(Silences.gaps(listOf(SourceSpan(0, 1_000_000), SourceSpan(1_500_000, 2_000_000)), 0, 2_000_000).isEmpty())
    }

    @Test
    fun cuttingPausesClosesTheGapsWithTheLinkedSound() {
        // A 10 s video with sound at frame 0 (25 fps).
        val t = Timeline().add(videoWithSound("v", 10), 0)
        val clip = t.clipsOn("Video 1").single()
        val gaps = listOf(SourceSpan(0, 1_000_000), SourceSpan(4_000_000, 6_000_000))
        val cut = Silences.cut(t, fm25, clip.id, gaps).ok().valid()
        // 10 s minus 3 s of pauses = 7 s = 175 frames, in two pieces; the sound follows.
        assertSpans(cut, "Video 1", 0L to 75L, 75L to 175L)
        assertSpans(cut, "Audio 1", 0L to 75L, 75L to 175L)
        assertEquals(1_000_000L, cut.clipsOn("Video 1")[0].sourceInUs)
        assertEquals(6_000_000L, cut.clipsOn("Video 1")[1].sourceInUs)
        assertTrue(Silences.cut(t, fm25, clip.id, listOf(SourceSpan(0, 10_000_000))) is EditResult.Rejected)
        assertTrue(Silences.cut(t, fm25, clip.id, emptyList()) is EditResult.Rejected)
    }
}
