package com.vedit.core.model.visual

import kotlin.math.cos
import kotlin.math.sin

/** A clip drawn on the preview and where it lands (bottom to top in a list). */
data class HitLayer(val clipId: String, val geometry: LayerGeometry)

/**
 * Tap to select on the preview (CapCut-style): the topmost visible clip under the finger, text included.
 * An exact hit on a higher layer wins; only if nothing is hit exactly does a finger-sized margin count.
 * Pure and unit-tested.
 */
object PreviewHitTest {
    /** The clip id under [p] (canvas pixels) among [bottomToTop], or null for empty canvas. */
    fun topmost(bottomToTop: List<HitLayer>, p: Pt, slop: Double = 0.0): String? =
        bottomToTop.lastOrNull { it.geometry.contains(p) }?.clipId
            ?: if (slop > 0) bottomToTop.lastOrNull { it.geometry.contains(p, slop) }?.clipId else null
}

/**
 * One step of a two-finger gesture on the preview (VID-02): zoom by [zoom] and turn by [turnDegrees]
 * (clockwise) about [pivot], the fingers' midpoint, then move by [pan]; all in canvas pixels. So the part
 * of the clip under the fingers stays under them, as in CapCut, instead of everything turning about the
 * clip's centre.
 */
object PivotGesture {
    fun apply(v: ClipVisual, canvasWidth: Int, canvasHeight: Int, pivot: Pt, pan: Pt, zoom: Double, turnDegrees: Double): ClipVisual {
        val cx = canvasWidth / 2.0 + v.x * canvasWidth
        val cy = canvasHeight / 2.0 + v.y * canvasHeight
        val rad = Math.toRadians(turnDegrees)
        val dx = cx - pivot.x
        val dy = cy - pivot.y
        val rx = (dx * cos(rad) - dy * sin(rad)) * zoom
        val ry = (dx * sin(rad) + dy * cos(rad)) * zoom
        val nx = pivot.x + rx + pan.x
        val ny = pivot.y + ry + pan.y
        return v.copy(
            x = (nx - canvasWidth / 2.0) / canvasWidth,
            y = (ny - canvasHeight / 2.0) / canvasHeight,
            scale = v.scale * zoom,
            rotation = v.rotation + turnDegrees,
        )
    }
}
