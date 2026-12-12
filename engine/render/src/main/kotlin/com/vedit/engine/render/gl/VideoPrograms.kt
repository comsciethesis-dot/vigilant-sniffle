package com.vedit.engine.render.gl

import com.vedit.core.model.VLog
import com.vedit.engine.render.decode.Transfer

/**
 * The programs that sample decoded video frames: SDR, or HDR tone mapping to SDR (PRV-01). The HDR programs compile on
 * first use; without GL_EXT_YUV_target the RGB path is used. Shared by the compositor and proxy making, so a proxy
 * of an HDR video is tone-mapped exactly as the preview would. GL thread only.
 */
internal class VideoPrograms(egl: EglCore) {
    private val sdr = LayerProgram.external(Shaders.VIDEO_SDR)
    private var packed: LayerProgram? = null
    private var hdrYuv: LayerProgram? = null
    private var hdrRgb: LayerProgram? = null
    private var hdrYuvFailed = !egl.extensions.contains("GL_EXT_YUV_target")

    fun forTransfer(transfer: Transfer): LayerProgram {
        if (transfer == Transfer.SDR) return sdr
        if (!hdrYuvFailed) {
            hdrYuv?.let { return it }
            try {
                return LayerProgram.external(Shaders.VIDEO_HDR_YUV).also { hdrYuv = it }
            } catch (e: IllegalStateException) {
                VLog.w(TAG, "YUV HDR shader unavailable, using the RGB path: ${e.message}")
                hdrYuvFailed = true
            }
        }
        return hdrRgb ?: LayerProgram.external(Shaders.VIDEO_HDR_RGB).also { hdrRgb = it }
    }

    /** Packed-alpha videos (AI-06), compiled on first use. This app writes them in SDR only. */
    fun packedAlpha(): LayerProgram = packed ?: LayerProgram.external(Shaders.VIDEO_SDR_PACKED).also { packed = it }

    fun release() {
        sdr.release()
        packed?.release()
        hdrYuv?.release()
        hdrRgb?.release()
    }

    private companion object {
        const val TAG = "VideoPrograms"
    }
}
