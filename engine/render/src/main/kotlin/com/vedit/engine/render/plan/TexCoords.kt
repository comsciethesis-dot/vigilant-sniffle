package com.vedit.engine.render.plan

/**
 * Texture coordinate matrices (column-major 4×4, as OpenGL expects) for a layer's quad, whose unit
 * coordinates run x right and y down over the upright picture. Pure maths, unit-tested.
 */
object TexCoords {
    val IDENTITY: FloatArray get() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

    /**
     * Maps upright display coordinates to the stored picture's coordinates (both y down), undoing a
     * clockwise display rotation of [rotationDegrees].
     */
    fun rotation(rotationDegrees: Int): FloatArray = when (Fit.normalizeRotation(rotationDegrees)) {
        90 -> affine(0f, -1f, 1f, 0f, 0f, 1f) // sx = dy, sy = 1 - dx
        180 -> affine(-1f, 0f, 0f, -1f, 1f, 1f) // sx = 1 - dx, sy = 1 - dy
        270 -> affine(0f, 1f, -1f, 0f, 1f, 0f) // sx = 1 - dy, sy = dx
        else -> IDENTITY
    }

    /** Picture coordinates (y down) to GL texture coordinates of a SurfaceTexture frame (t = 0 at the bottom). */
    val FLIP_Y: FloatArray get() = affine(1f, 0f, 0f, -1f, 0f, 1f)

    /** For a video frame: the SurfaceTexture's own [surfaceTextureMatrix] after the flip and rotation. */
    fun video(rotationDegrees: Int, surfaceTextureMatrix: FloatArray, pack: FloatArray = IDENTITY): FloatArray =
        multiply(surfaceTextureMatrix, multiply(FLIP_Y, multiply(pack, rotation(rotationDegrees))))

    /**
     * Packed-alpha videos (AI-06): maps the picture's own coded coordinates (0..1, y down) into its half of the coded
     * frame ([matte] false) or into the alpha's half ([matte] true). [codedAlong] is the coded frame's size in pixels
     * along the packing axis; each half is inset by half of one of its texels so linear filtering never mixes the two.
     */
    fun packed(layout: com.vedit.core.model.PackedAlpha, matte: Boolean, codedAlong: Int): FloatArray {
        val inset = 0.5f / codedAlong.coerceAtLeast(2)
        val span = 0.5f - 2 * inset
        val start = (if (matte) 0.5f else 0f) + inset
        return when (layout) {
            com.vedit.core.model.PackedAlpha.BELOW -> affine(1f, 0f, 0f, span, 0f, start)
            com.vedit.core.model.PackedAlpha.RIGHT -> affine(span, 0f, 0f, 1f, start, 0f)
        }
    }

    /** For a photo uploaded from a bitmap (row 0 is the top, at t = 0): rotation only. */
    fun photo(): FloatArray = IDENTITY

    /** Applies [m] to the point ([x], [y]). */
    fun apply(m: FloatArray, x: Float, y: Float): Pair<Float, Float> = (m[0] * x + m[4] * y + m[12]) to (m[1] * x + m[5] * y + m[13])

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (col in 0 until 4) for (row in 0 until 4) {
            var sum = 0f
            for (k in 0 until 4) sum += a[k * 4 + row] * b[col * 4 + k]
            r[col * 4 + row] = sum
        }
        return r
    }

    /** x' = [a] x + [c] y + [e]; y' = [b] x + [d] y + [f]. */
    private fun affine(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) =
        floatArrayOf(a, b, 0f, 0f, c, d, 0f, 0f, 0f, 0f, 1f, 0f, e, f, 0f, 1f)
}
