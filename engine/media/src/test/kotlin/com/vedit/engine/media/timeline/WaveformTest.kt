package com.vedit.engine.media.timeline

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class WaveformTest {

    @Test fun oneBucketPerHundredthOfASecondAtAnySampleRate() {
        for (rate in listOf(8_000, 22_050, 44_100, 48_000, 96_000)) {
            val acc = WaveformAccumulator(100)
            acc.setFormat(rate, 2)
            // Ten seconds of stereo silence, fed in odd-sized chunks.
            var left = rate * 10
            while (left > 0) {
                val frames = minOf(left, 1_237)
                acc.addPcm16(ShortArray(frames * 2))
                left -= frames
            }
            val w = acc.finish()
            assertEquals("rate $rate", 1000, w.peaks.size)
            assertEquals(10_000_000L, w.durationUs)
        }
    }

    @Test fun peakIsTheLoudestSampleOnAnyChannel() {
        val acc = WaveformAccumulator(100)
        acc.setFormat(48_000, 2)
        val samples = ShortArray(480 * 2 * 3)
        samples[1] = 16_384 // bucket 0, right channel: half scale
        samples[960 + 200] = -32_768 // bucket 1, left: full scale
        acc.addPcm16(samples)
        val w = acc.finish()
        assertEquals(3, w.peaks.size)
        assertEquals(128, w.peaks[0].toInt() and 0xFF)
        assertEquals(255, w.peaks[1].toInt() and 0xFF)
        assertEquals(0, w.peaks[2].toInt() and 0xFF)
    }

    @Test fun floatSamplesAndPartialLastBucket() {
        val acc = WaveformAccumulator(100)
        acc.setFormat(44_100, 1)
        acc.addFloat(FloatArray(441) { if (it == 10) -0.5f else 0f })
        acc.addFloat(FloatArray(100) { 2f }) // out of range is clamped
        val w = acc.finish()
        assertEquals(2, w.peaks.size)
        assertEquals(128, w.peaks[0].toInt() and 0xFF)
        assertEquals(255, w.peaks[1].toInt() and 0xFF)
    }

    @Test fun formatChangeMidStreamKeepsCounting() {
        val acc = WaveformAccumulator(100)
        acc.setFormat(48_000, 1)
        acc.addPcm16(ShortArray(48_000))
        acc.setFormat(44_100, 2)
        acc.addPcm16(ShortArray(44_100 * 2))
        assertEquals(200, acc.finish().peaks.size)
    }

    @Test fun peakOverARangeOfSourceTime() {
        val peaks = ByteArray(500) { if (it == 250) 200.toByte() else 10 }
        val w = Waveform(100, peaks)
        assertEquals(200 / 255f, w.peak(2_500_000, 2_510_000), 1e-6f)
        assertEquals(200 / 255f, w.peak(2_000_000, 3_000_000), 1e-6f)
        assertEquals(10 / 255f, w.peak(0, 2_500_000), 1e-6f)
        assertEquals(10 / 255f, w.peak(9_000_000, 9_500_000), 1e-6f) // past the end: last bucket
        assertEquals(0f, Waveform(100, ByteArray(0)).peak(0, 1_000_000), 0f)
    }

    @Test fun encodeDecodeRoundTripAndDamagedFilesAreRejected() {
        val w = Waveform(100, ByteArray(1234) { (it * 7).toByte() })
        val bytes = w.encode()
        val back = Waveform.decode(bytes.inputStream())
        assertEquals(100, back.bucketsPerSecond)
        assertArrayEquals(w.peaks, back.peaks)
        assertThrows(IOException::class.java) { Waveform.decode(bytes.copyOf(bytes.size - 1).inputStream()) }
        assertThrows(IOException::class.java) { Waveform.decode(ByteArray(16).inputStream()) }
    }
}
