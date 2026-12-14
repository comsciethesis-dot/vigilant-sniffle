package com.vedit.core.model.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** FX-16: a tracked pose is looked up by source time, blended between close frames, and stored exactly. */
class PoseTrackTest {
    private val n = PoseLandmarks.COUNT

    /** Frames at [times]; point k of frame i at x = 0.1·i + 0.01·k, y = 0.5, visibility 90. */
    private fun track(vararg times: Long): PoseTrack {
        val xs = ShortArray(times.size * n) { PoseTrack.quantize(0.1f * (it / n) + 0.01f * (it % n)) }
        val ys = ShortArray(times.size * n) { PoseTrack.quantize(0.5f) }
        val vis = ByteArray(times.size * n) { 90 }
        return PoseTrack(times, xs, ys, vis)
    }

    @Test fun framesAreBlendedOnlyWhenClose() {
        val t = track(0, 33_333, 66_667, 400_000)
        val out = FloatArray(n * 3)
        assertTrue(t.at(0, out))
        assertEquals(0.0f, out[0], 1e-4f)
        assertEquals(0.01f * 5, out[5 * 3], 1e-4f)
        assertEquals(0.9f, out[2], 1e-4f)
        // Halfway between the first two frames.
        assertTrue(t.at(16_667, out))
        assertEquals(0.05f, out[0], 2e-4f)
        assertEquals(0.5f, out[1], 1e-4f)
        // 66.7 ms and 400 ms are too far apart to blend: near 66.7 ms the last pose holds briefly, then nothing.
        assertTrue(t.at(100_000, out))
        assertEquals(0.2f, out[0], 1e-4f)
        assertFalse(t.at(200_000, out))
        assertTrue(t.at(380_000, out))
        assertEquals(0.3f, out[0], 1e-4f)
        assertFalse(t.at(-60_000, out))
        assertFalse(t.at(500_000, out))
        assertFalse(track().at(0, out))
    }

    @Test fun theFileFormatRoundTripsAndRefusesDamage() {
        val t = track(0, 33_333, 66_667)
        val bytes = PoseTrackCodec.encode(t)
        assertEquals(16 + 3 * (8 + n * 5), bytes.size)
        val back = PoseTrackCodec.decode(bytes)
        assertArrayEquals(t.timesUs, back.timesUs)
        assertArrayEquals(t.xs, back.xs)
        assertArrayEquals(t.ys, back.ys)
        assertArrayEquals(t.visibility, back.visibility)
        for ((bad, why) in listOf(bytes.copyOf(bytes.size - 1) to "bytes", ByteArray(20) to "not a pose track", bytes.copyOf().also { it[7] = 9 } to "version")) {
            try {
                PoseTrackCodec.decode(bad)
                fail("damaged file accepted ($why)")
            } catch (e: IOException) {
                assertTrue(e.message, e.message!!.contains(why))
            }
        }
    }

    @Test fun pointsOutsideThePictureAreKept() {
        assertEquals(-0.25f, PoseTrack.quantize(-0.25f) / PoseTrack.SCALE, 1e-4f)
        assertEquals(1.3f, PoseTrack.quantize(1.3f) / PoseTrack.SCALE, 1e-4f)
        assertEquals(32_000.toShort(), PoseTrack.quantize(9f))
    }
}
