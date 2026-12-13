package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** AI-03: what Whisper writes for music and noise, and its loops, never become captions. Inputs are real outputs. */
class SpeechCleanupTest {
    @Test
    fun soundTagsAreNotCaptions() {
        for (t in listOf("[Music]", " (music)", "*sad*", "*sad music*", "[BLANK_AUDIO]", "♪♪", "(Bunga)")) {
            assertEquals(t, "", SpeechText.cleanRecognized(t))
        }
        assertEquals("Hindi ko alam", SpeechText.cleanRecognized("[Music] Hindi ko alam ♪"))
    }

    @Test
    fun anUnclosedTagRunsToTheEnd() {
        assertEquals("", SpeechText.cleanRecognized("[Song ang ang ang ang ang"))
        assertEquals("ang kota", SpeechText.cleanRecognized("ang kota (Song kong kong"))
    }

    @Test
    fun loopsAreCutToOneButPairsStay() {
        assertEquals("Song ang kong", SpeechText.cleanRecognized("Song ang kong kong kong kong kong kong"))
        assertEquals("koalit koo sa koalit", SpeechText.cleanRecognized("koalit koo sa koalit koalit koalit koalit"))
        assertEquals("araw araw", SpeechText.cleanRecognized("araw araw"))
        assertEquals("黏", SpeechText.cleanRecognized("黏黏黏黏黏黏黏黏"))
        assertEquals("はは", SpeechText.cleanRecognized("はは"))
    }

    @Test
    fun speechIsKept() {
        val line = "'Somonon' mando ko na 'Hero' Hindi ko inagalang la"
        assertEquals(line, SpeechText.cleanRecognized(line))
        assertEquals("Tumunod mando ko na hilo", SpeechText.cleanRecognized("  Tumunod  mando ko na hilo "))
    }
}
