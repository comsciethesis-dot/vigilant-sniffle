package com.vedit.core.model.visual

import kotlin.math.abs

/** A guide line the clip snapped to, for drawing: vertical lines have an x, horizontal ones a y. */
data class Guide(val vertical: Boolean, val position: Double)

/** The snapped centre and rotation, and the guides that caught it. */
data class SnapResult(val visual: ClipVisual, val guides: List<Guide>, val rotationSnapped: Boolean)

/**
 * Snapping while the owner moves or rotates a clip on the preview (VID-02): the clip's centre to the
 * canvas centre lines, its bounding edges to the canvas edges and centre lines, and its rotation to
 * multiples of 90°. Distances are in canvas pixels, so the caller converts the finger threshold.
 */
object Snapping2D {
    /** Rotation catches a multiple of 90° within this many degrees (M3 Part C2: about 3°). */
    const val ROTATION_SNAP_DEG = 3.0

    fun snap(
        v: ClipVisual,
        pictureWidth: Int,
        pictureHeight: Int,
        canvasWidth: Int,
        canvasHeight: Int,
        thresholdPx: Double,
        rotationThresholdDeg: Double = ROTATION_SNAP_DEG,
    ): SnapResult = snap(v, { VisualGeometry.layer(pictureWidth, pictureHeight, canvasWidth, canvasHeight, it) }, canvasWidth, canvasHeight, thresholdPx, rotationThresholdDeg)

    /** The same for any clip shape: [geometryOf] places the clip for a look (a picture, or a text box). */
    fun snap(
        v: ClipVisual,
        geometryOf: (ClipVisual) -> LayerGeometry,
        canvasWidth: Int,
        canvasHeight: Int,
        thresholdPx: Double,
        rotationThresholdDeg: Double = ROTATION_SNAP_DEG,
    ): SnapResult {
        var out = v
        var rotationSnapped = false
        // The multiple of 90 nearest to the current, unbounded angle (450 snaps to 450, never back to 0).
        val nearest = Math.round(v.rotation / 90.0) * 90.0
        if (abs(v.rotation - nearest) <= rotationThresholdDeg && v.rotation != nearest) {
            out = out.copy(rotation = nearest)
            rotationSnapped = true
        } else if (v.rotation == nearest) {
            rotationSnapped = true
        }
        val g = geometryOf(out)
        val b = g.bounds
        val guides = mutableListOf<Guide>()
        val w = canvasWidth.toDouble()
        val h = canvasHeight.toDouble()
        // Candidate offsets: the clip's centre or an edge landing on a canvas line.
        val dx = best(listOf(g.centerX to listOf(w / 2), b[0] to listOf(0.0, w / 2), b[2] to listOf(w, w / 2)), thresholdPx)
        val dy = best(listOf(g.centerY to listOf(h / 2), b[1] to listOf(0.0, h / 2), b[3] to listOf(h, h / 2)), thresholdPx)
        if (dx != null) {
            out = out.copy(x = out.x + dx.first / w)
            guides += Guide(vertical = true, position = dx.second)
        }
        if (dy != null) {
            out = out.copy(y = out.y + dy.first / h)
            guides += Guide(vertical = false, position = dy.second)
        }
        return SnapResult(out, guides, rotationSnapped)
    }

    /** The smallest move (and the line) that puts one of the values on one of its lines, within [threshold]. */
    private fun best(candidates: List<Pair<Double, List<Double>>>, threshold: Double): Pair<Double, Double>? {
        var result: Pair<Double, Double>? = null
        for ((value, lines) in candidates) for (line in lines) {
            val d = line - value
            if (abs(d) <= threshold && (result == null || abs(d) < abs(result.first))) result = d to line
        }
        return result
    }
}
