package com.vedit.engine.render.plan

import com.vedit.core.model.ai.PoseLandmarks
import com.vedit.core.model.ai.PoseTrack
import com.vedit.core.model.timeline.PoseRef
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.VisualGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-16: pose effects see the body points where the layer shows them, now and 0.1 s and 0.2 s before. */
class PoseUniformsTest {
    private val n = PoseLandmarks.COUNT

    /** 30 frames a second for 1 s; every point of frame i at (0.25 + 0.01 i, 0.5). */
    private val track = run {
        val frames = 30
        val times = LongArray(frames) { it * 33_333L }
        PoseTrack(
            times,
            ShortArray(frames * n) { PoseTrack.quantize(0.25f + 0.01f * (it / n)) },
            ShortArray(frames * n) { PoseTrack.quantize(0.5f) },
            ByteArray(frames * n) { 100 },
        )
    }

    @Test fun pointsLandWhereTheLayerShowsThem() {
        val out = FloatArray(3 * PoseUniforms.FLOATS)
        // A 1920×1080 picture filling a 1920×1080 canvas: picture fractions are canvas fractions.
        val full = VisualGeometry.layer(1920, 1080, 1920, 1080, ClipVisual.DEFAULT)
        assertTrue(PoseUniforms.fill(track, PoseRef("x"), 500_000, full, 1920, 1080, out))
        assertEquals(0.25f + 0.01f * 15, out[0], 1e-3f)
        assertEquals(0.5f, out[1], 1e-3f)
        assertEquals(1f, out[2], 1e-3f)
        // 0.1 s and 0.2 s earlier: three and six frames back.
        assertEquals(0.25f + 0.01f * 12, out[PoseUniforms.FLOATS], 1e-3f)
        assertEquals(0.25f + 0.01f * 9, out[2 * PoseUniforms.FLOATS], 1e-3f)
        // Mirrored and at half size in the right half of the canvas: x is flipped, then halved and moved.
        val half = VisualGeometry.layer(1920, 1080, 1920, 1080, ClipVisual(scale = 0.5, x = 0.25, flipH = true))
        PoseUniforms.fill(track, PoseRef("x"), 500_000, half, 1920, 1080, out)
        val q = half.toCanvas(1 - (0.25 + 0.01 * 15), 0.5)
        assertEquals((q.x / 1920).toFloat(), out[0], 1e-3f)
        assertEquals((q.y / 1080).toFloat(), out[1], 1e-3f)
        assertTrue(out[0] > 0.5f)
    }

    @Test fun theOffsetMovesTheLookupAndUntrackedMomentsAreInvisible() {
        val out = FloatArray(3 * PoseUniforms.FLOATS)
        val full = VisualGeometry.layer(1920, 1080, 1920, 1080, ClipVisual.DEFAULT)
        // A cut-out that starts 0.4 s into the source: its time 0.1 s is the source's 0.5 s.
        assertTrue(PoseUniforms.fill(track, PoseRef("x", 400_000), 100_000, full, 1920, 1080, out))
        assertEquals(0.25f + 0.01f * 15, out[0], 1e-3f)
        // Past the tracked second nothing is seen, now or before.
        assertFalse(PoseUniforms.fill(track, PoseRef("x"), 2_000_000, full, 1920, 1080, out))
        assertTrue((0 until n).all { out[it * 3 + 2] == 0f && out[PoseUniforms.FLOATS + it * 3 + 2] == 0f })
    }

    @Test fun theTilePersonHasArmsAndFeetInTheTile() {
        val out = FloatArray(3 * PoseUniforms.FLOATS)
        PoseUniforms.sample(1.0, 16f / 9f, out)
        for (k in listOf(PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST, PoseLandmarks.LEFT_FOOT, PoseLandmarks.RIGHT_FOOT, PoseLandmarks.NOSE)) {
            assertTrue("point $k", out[k * 3] in 0f..1f && out[k * 3 + 1] in 0f..1f && out[k * 3 + 2] > 0.5f)
        }
        // The hands move between the three moments, so trails have length.
        assertTrue(out[PoseLandmarks.LEFT_WRIST * 3 + 1] != out[PoseUniforms.FLOATS + PoseLandmarks.LEFT_WRIST * 3 + 1])
    }
}
