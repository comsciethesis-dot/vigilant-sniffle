package com.vedit.engine.render.plan

import com.vedit.core.model.ai.PoseLandmarks
import com.vedit.core.model.ai.PoseTrack
import com.vedit.core.model.timeline.PoseRef
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.Pt
import kotlin.math.PI
import kotlin.math.sin

/**
 * The body points a pose effect (FX-16) reads, for one layer at one moment: `uPose`, `uPoseB` and `uPoseC` (now, 0.1 s
 * and 0.2 s earlier in the source), each 33 × (x, y, visibility), with x and y in canvas coordinates (0..1, y down)
 * where the layer shows that point of its picture: its crop, flips, size, turn and place all apply. A moment with no
 * tracked person has visibility 0 everywhere, so the effect draws nothing there. Pure.
 */
object PoseUniforms {
    const val FLOATS = PoseLandmarks.COUNT * 3
    /** How far back in the source each of the three poses is. */
    val HISTORY_US = longArrayOf(0, 100_000, 200_000)

    /** Fills [out] (3 × [FLOATS]); returns true when the person was tracked at [sourceUs]. */
    fun fill(track: PoseTrack, ref: PoseRef, sourceUs: Long, geometry: LayerGeometry, canvasWidth: Int, canvasHeight: Int, out: FloatArray): Boolean {
        require(out.size >= 3 * FLOATS)
        val point = FloatArray(FLOATS)
        var now = false
        for ((h, back) in HISTORY_US.withIndex()) {
            val base = h * FLOATS
            if (!track.at(sourceUs + ref.offsetUs - back, point)) {
                java.util.Arrays.fill(out, base, base + FLOATS, 0f)
                continue
            }
            if (h == 0) now = true
            for (k in 0 until PoseLandmarks.COUNT) {
                val q = geometry.quadOfPicture(Pt(point[k * 3].toDouble(), point[k * 3 + 1].toDouble()))
                val c = geometry.toCanvas(q.x, q.y)
                out[base + k * 3] = (c.x / canvasWidth).toFloat()
                out[base + k * 3 + 1] = (c.y / canvasHeight).toFloat()
                out[base + k * 3 + 2] = point[k * 3 + 2]
            }
        }
        return now
    }

    /**
     * The effect tiles' sample person (FX-16): a small whole figure whose head is the tile scene's head, waving both
     * arms and stepping, at [seconds] (and 0.1 s and 0.2 s earlier, for trails). [aspect] is the tile's width / height.
     */
    fun sample(seconds: Double, aspect: Float, out: FloatArray) {
        require(out.size >= 3 * FLOATS)
        for ((h, back) in HISTORY_US.withIndex()) {
            val t = seconds - back / 1e6
            val base = h * FLOATS
            java.util.Arrays.fill(out, base, base + FLOATS, 0f)
            // In canvas heights, x from the figure's middle (it sways like the scene's figure).
            val cx = aspect * 0.42 + 0.02 * sin(t * 1.7)
            fun put(k: Int, x: Double, y: Double) {
                out[base + k * 3] = ((cx + x) / aspect).toFloat()
                out[base + k * 3 + 1] = y.toFloat()
                out[base + k * 3 + 2] = 0.95f
            }
            val wave = sin(t * 3.0)
            val step = sin(t * 4.0 + PI / 2)
            put(PoseLandmarks.NOSE, 0.0, 0.52)
            put(PoseLandmarks.LEFT_EYE, -0.03, 0.49)
            put(PoseLandmarks.RIGHT_EYE, 0.03, 0.49)
            put(7, -0.07, 0.5)
            put(8, 0.07, 0.5)
            put(PoseLandmarks.LEFT_SHOULDER, -0.13, 0.66)
            put(PoseLandmarks.RIGHT_SHOULDER, 0.13, 0.66)
            put(PoseLandmarks.LEFT_ELBOW, -0.24, 0.6 - 0.03 * wave)
            put(PoseLandmarks.RIGHT_ELBOW, 0.24, 0.6 + 0.03 * wave)
            put(PoseLandmarks.LEFT_WRIST, -0.3, 0.46 - 0.08 * wave)
            put(PoseLandmarks.RIGHT_WRIST, 0.3, 0.46 + 0.08 * wave)
            put(PoseLandmarks.LEFT_INDEX, -0.32, 0.42 - 0.09 * wave)
            put(PoseLandmarks.RIGHT_INDEX, 0.32, 0.42 + 0.09 * wave)
            put(PoseLandmarks.LEFT_HIP, -0.07, 0.82)
            put(PoseLandmarks.RIGHT_HIP, 0.07, 0.82)
            put(PoseLandmarks.LEFT_KNEE, -0.09 - 0.02 * step, 0.9)
            put(PoseLandmarks.RIGHT_KNEE, 0.09 + 0.02 * step, 0.9)
            put(PoseLandmarks.LEFT_ANKLE, -0.1 - 0.04 * step, 0.96)
            put(PoseLandmarks.RIGHT_ANKLE, 0.1 + 0.04 * step, 0.96)
            put(29, -0.11 - 0.04 * step, 0.975)
            put(30, 0.11 + 0.04 * step, 0.975)
            put(PoseLandmarks.LEFT_FOOT, -0.13 - 0.04 * step, 0.985)
            put(PoseLandmarks.RIGHT_FOOT, 0.13 + 0.04 * step, 0.985)
        }
    }
}
