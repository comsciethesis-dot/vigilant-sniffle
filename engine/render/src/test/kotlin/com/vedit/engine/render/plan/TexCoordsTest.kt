package com.vedit.engine.render.plan

import org.junit.Assert.assertEquals
import org.junit.Test

/** Rotation metadata is honoured: each corner of the upright picture samples the right corner of the stored one. */
class TexCoordsTest {
    private fun assertMaps(m: FloatArray, from: Pair<Float, Float>, to: Pair<Float, Float>) {
        val (x, y) = TexCoords.apply(m, from.first, from.second)
        assertEquals("x of $from", to.first, x, 1e-6f)
        assertEquals("y of $from", to.second, y, 1e-6f)
    }

    @Test fun rotationsPickTheRightCorners() {
        // Upright top-left is the stored picture's bottom-left after a 90° clockwise rotation.
        assertMaps(TexCoords.rotation(90), 0f to 0f, 0f to 1f)
        assertMaps(TexCoords.rotation(90), 1f to 0f, 0f to 0f)
        assertMaps(TexCoords.rotation(180), 0f to 0f, 1f to 1f)
        assertMaps(TexCoords.rotation(270), 0f to 0f, 1f to 0f)
        assertMaps(TexCoords.rotation(270), 0f to 1f, 0f to 0f)
        assertMaps(TexCoords.rotation(0), 0.25f to 0.75f, 0.25f to 0.75f)
    }

    @Test fun videoFramesAreFlippedIntoGlTextureSpace() {
        // With an identity SurfaceTexture matrix, the top of the picture is t = 1.
        val m = TexCoords.video(0, TexCoords.IDENTITY)
        assertMaps(m, 0f to 0f, 0f to 1f)
        assertMaps(m, 1f to 1f, 1f to 0f)
        // A SurfaceTexture crop (scale 0.5 in x) is applied last.
        val crop = TexCoords.IDENTITY.also { it[0] = 0.5f }
        assertMaps(TexCoords.video(0, crop), 1f to 0f, 0.5f to 1f)
    }
}
