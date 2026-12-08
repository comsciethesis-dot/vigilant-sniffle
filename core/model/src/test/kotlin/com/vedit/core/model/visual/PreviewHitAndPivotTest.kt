package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tap to select picks the topmost clip under the finger; two-finger gestures pivot about the fingers. */
class PreviewHitAndPivotTest {
    private val canvasW = 1080
    private val canvasH = 1920
    private fun box(id: String, w: Double, h: Double, v: ClipVisual) = HitLayer(id, VisualGeometry.box(w, h, canvasW, canvasH, v))

    @Test fun topmostLayerUnderTheFingerWins() {
        val main = HitLayer("main", VisualGeometry.layer(1080, 1920, canvasW, canvasH, ClipVisual()))
        val overlay = box("overlay", 400.0, 400.0, ClipVisual(x = 0.1))
        val text = box("text", 300.0, 100.0, ClipVisual(y = -0.3))
        val layers = listOf(main, overlay, text)
        assertEquals("overlay", PreviewHitTest.topmost(layers, Pt(640.0, 960.0)))
        assertEquals("text", PreviewHitTest.topmost(layers, Pt(540.0, 960.0 - 0.3 * 1920)))
        assertEquals("main", PreviewHitTest.topmost(layers, Pt(50.0, 1800.0)))
        // Without the main video, the same spot is empty canvas.
        assertNull(PreviewHitTest.topmost(listOf(overlay, text), Pt(50.0, 1800.0)))
    }

    @Test fun rotatedClipsAreHitByTheirRotatedShape() {
        val bar = box("bar", 800.0, 50.0, ClipVisual(rotation = 90.0))
        assertEquals("bar", PreviewHitTest.topmost(listOf(bar), Pt(540.0, 960.0 + 350)))
        assertNull(PreviewHitTest.topmost(listOf(bar), Pt(540.0 + 350, 960.0)))
    }

    @Test fun slopOnlyCountsWhenNothingIsHitExactly() {
        val a = box("a", 100.0, 100.0, ClipVisual(x = -0.2))
        val b = box("b", 100.0, 100.0, ClipVisual())
        // 10 px left of b: within b's slop, but a is not hit exactly either → b.
        assertEquals("b", PreviewHitTest.topmost(listOf(b, a), Pt(480.0, 960.0), slop = 20.0))
        assertNull(PreviewHitTest.topmost(listOf(b, a), Pt(480.0, 960.0)))
    }

    @Test fun pinchAndRotateKeepThePointUnderTheFingersInPlace() {
        val start = ClipVisual(x = 0.1, y = -0.05, scale = 0.5, rotation = 10.0)
        val g0 = VisualGeometry.box(600.0, 300.0, canvasW, canvasH, start)
        val pivot = g0.toCanvas(0.8, 0.3) // a point on the clip, off its centre
        val after = PivotGesture.apply(start, canvasW, canvasH, pivot, Pt(0.0, 0.0), zoom = 1.7, turnDegrees = 33.0)
        assertEquals(0.85, after.scale, 1e-9)
        assertEquals(43.0, after.rotation, 1e-9)
        val g1 = VisualGeometry.box(600.0, 300.0, canvasW, canvasH, after)
        val same = g1.toCanvas(0.8, 0.3)
        assertEquals(pivot.x, same.x, 1e-6)
        assertEquals(pivot.y, same.y, 1e-6)
        // A pan moves everything by the pan.
        val panned = PivotGesture.apply(start, canvasW, canvasH, pivot, Pt(108.0, -192.0), zoom = 1.0, turnDegrees = 0.0)
        assertEquals(start.x + 0.1, panned.x, 1e-9)
        assertEquals(start.y - 0.1, panned.y, 1e-9)
    }
}
