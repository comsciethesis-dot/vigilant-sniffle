package com.vedit.core.model.visual

/**
 * The blend formulas (VID-08), on 0..1 gamma-encoded SDR values, as the compositor's shader computes
 * them ([com.vedit.core.model.visual.BlendMode]). Separable modes of the W3C Compositing and Blending
 * spec, then "source over" with the layer's alpha (picture alpha × opacity) onto an opaque canvas:
 * `result = (1 − a) × backdrop + a × B(backdrop, source)`. Kept here so tests can compare the GPU output.
 */
object BlendMath {
    fun channel(mode: BlendMode, cb: Double, cs: Double): Double = when (mode) {
        BlendMode.NORMAL -> cs
        BlendMode.MULTIPLY -> cb * cs
        BlendMode.SCREEN -> cb + cs - cb * cs
        BlendMode.OVERLAY -> if (cb <= 0.5) 2 * cb * cs else 1 - 2 * (1 - cb) * (1 - cs)
        BlendMode.LIGHTEN -> maxOf(cb, cs)
        BlendMode.DARKEN -> minOf(cb, cs)
    }

    /** One channel of the composited result for a layer value [cs] with alpha [alpha] over [cb]. */
    fun composite(mode: BlendMode, cb: Double, cs: Double, alpha: Double): Double = (1 - alpha) * cb + alpha * channel(mode, cb, cs)

    /** The same on 8-bit RGB (0xRRGGBB), rounded. */
    fun composite(mode: BlendMode, backdrop: Int, source: Int, alpha: Double): Int {
        var out = 0
        for (shift in intArrayOf(16, 8, 0)) {
            val cb = ((backdrop shr shift) and 0xFF) / 255.0
            val cs = ((source shr shift) and 0xFF) / 255.0
            val v = Math.round(composite(mode, cb, cs, alpha).coerceIn(0.0, 1.0) * 255).toInt()
            out = out or (v shl shift)
        }
        return out
    }
}
