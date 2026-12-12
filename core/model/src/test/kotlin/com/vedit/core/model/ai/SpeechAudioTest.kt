package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SpeechAudioTest {
    private fun tone(hz: Double, frames: Int) = FloatArray(frames * 2) { i -> sin(2 * PI * hz * (i / 2) / 48_000).toFloat() * 0.5f }
    private fun rms(a: FloatArray, from: Int) = sqrt(a.drop(from).sumOf { it.toDouble() * it } / (a.size - from))

    @Test fun downsamplesToAThirdKeepingSpeechAndRemovingWhatWouldAlias() {
        val frames = 48_000
        val s = SpeechAudio(3)
        // Pushed in odd-sized pieces, the result is the same length as in one go.
        val input = tone(1_000.0, frames)
        val parts = listOf(0, 1_001, 20_000, 33_333, frames)
        val out = parts.zipWithNext().flatMap { (a, b) -> s.push(input.copyOfRange(a * 2, b * 2), b - a).toList() }
        assertEquals(16_000, out.size)
        val speech = rms(out.toFloatArray(), 200)
        assertEquals(0.5 / sqrt(2.0), speech, 0.01)
        // 12 kHz would fold to 4 kHz at 16 kHz: it must be filtered out.
        val folded = rms(SpeechAudio(3).push(tone(12_000.0, frames), frames), 200)
        assertTrue("12 kHz leaked: $folded", folded < 0.005)
    }

    @Test fun at48kItOnlyAveragesTheChannels() {
        val s = SpeechAudio(1)
        val out = s.push(floatArrayOf(1f, 0f, -0.5f, -0.5f), 2)
        assertEquals(2, out.size)
        assertTrue(abs(out[0] - 0.5f) < 1e-6 && abs(out[1] + 0.5f) < 1e-6)
    }
}
