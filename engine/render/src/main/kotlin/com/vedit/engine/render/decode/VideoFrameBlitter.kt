package com.vedit.engine.render.decode

import android.opengl.GLES30
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.engine.render.gl.EglCore
import com.vedit.engine.render.gl.VideoPrograms

/**
 * Draws a decoder's current frame over the whole current surface, as coded (no rotation), tone-mapping HDR to SDR
 * with the preview's own programs. Used to make proxy files (PRV-08). GL thread only.
 */
class VideoFrameBlitter(egl: EglCore) : AutoCloseable {
    private val programs = VideoPrograms(egl)

    /** Draws [decoder]'s frame into a [width]×[height] surface that is current. */
    fun draw(decoder: VideoClipDecoder, width: Int, height: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        programs.forTransfer(decoder.transfer).draw(decoder.texture, FULL_QUAD, decoder.texMatrix(0), decoder.transfer.shaderValue, decoder.fullRange)
    }

    override fun close() = programs.release()

    private companion object {
        /** Quad (u, v), y down, to the whole surface. */
        val FULL_QUAD: FloatArray = LayerGeometry.affine(2.0, 0.0, 0.0, -2.0, -1.0, 1.0)
    }
}
