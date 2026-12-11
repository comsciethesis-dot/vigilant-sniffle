package com.vedit.engine.export

import android.media.MediaCodecList
import android.media.MediaFormat
import com.vedit.core.model.FrameRate
import com.vedit.core.model.Resolution
import com.vedit.core.model.perf.CodecPreference
import com.vedit.engine.export.plan.EncoderCandidate
import com.vedit.engine.export.plan.EncoderChoice
import com.vedit.engine.export.plan.EncoderDecision

/**
 * The device's H.264 encoders as MediaCodecList reports them at run time (CLAUDE.md "Detect, don't
 * assume"), turned into an [EncoderDecision] by [EncoderChoice].
 */
object EncoderSupport {
    /** The device's H.264 encoders, read once from MediaCodecList (they don't change while the app runs). */
    private val avcEncoders by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) } }
    }

    fun candidates(size: Resolution, rate: FrameRate): List<EncoderCandidate> {
        val fps = rate.numerator.toDouble() / rate.denominator
        // Settings › Preview › Hardware acceleration off (SET-05): software encoders only.
        return avcEncoders.filter { CodecPreference.hardware || it.isSoftwareOnly }
            .mapNotNull { info ->
                val video = runCatching { info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities }.getOrNull() ?: return@mapNotNull null
                val sizeOk = video.isSizeSupported(size.width, size.height)
                EncoderCandidate(
                    name = info.name,
                    hardware = info.isHardwareAccelerated && !info.isSoftwareOnly,
                    maxWidth = video.supportedWidths.upper,
                    maxHeight = video.supportedHeights.upper,
                    sizeSupported = sizeOk,
                    rateSupported = sizeOk && video.areSizeAndRateSupported(size.width, size.height, fps),
                )
            }
    }

    fun choose(size: Resolution, rate: FrameRate): EncoderDecision =
        when (val d = EncoderChoice.choose(candidates(size, rate), size.width, size.height, rate.label)) {
            is EncoderDecision.Refuse -> EncoderDecision.Refuse(CodecPreference.prefix() + d.reason)
            else -> d
        }
}
