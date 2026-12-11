package com.vedit.engine.export

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import com.vedit.core.model.FrameRate
import com.vedit.core.model.Resolution
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.perf.CodecPreference
import com.vedit.engine.export.plan.EncoderCandidate
import com.vedit.engine.export.plan.EncoderChoice
import com.vedit.engine.export.plan.EncoderDecision

/**
 * The device's H.264 and HEVC encoders as MediaCodecList reports them at run time (CLAUDE.md "Detect, don't
 * assume"), turned into an [EncoderDecision] by [EncoderChoice] (EXP-08, EXP-10).
 */
object EncoderSupport {
    /** The device's encoders by codec, read once from MediaCodecList (they don't change while the app runs). */
    private val encoders: Map<VideoCodec, List<MediaCodecInfo>> by lazy {
        val all = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        VideoCodec.entries.associateWith { c -> all.filter { it.supportedTypes.any { t -> t.equals(c.mime, ignoreCase = true) } } }
    }

    fun candidates(size: Resolution, rate: FrameRate, codec: VideoCodec = VideoCodec.H264): List<EncoderCandidate> {
        val fps = rate.numerator.toDouble() / rate.denominator
        // Settings › Preview › Hardware acceleration off (SET-05): software encoders only.
        return encoders.getValue(codec).filter { CodecPreference.hardware || it.isSoftwareOnly }
            .mapNotNull { info ->
                val video = runCatching { info.getCapabilitiesForType(codec.mime).videoCapabilities }.getOrNull() ?: return@mapNotNull null
                val sizeOk = video.isSizeSupported(size.width, size.height)
                EncoderCandidate(
                    name = info.name,
                    hardware = info.isHardwareAccelerated && !info.isSoftwareOnly,
                    maxWidth = video.supportedWidths.upper,
                    maxHeight = video.supportedHeights.upper,
                    sizeSupported = sizeOk,
                    rateSupported = sizeOk && video.areSizeAndRateSupported(size.width, size.height, fps),
                    maxFpsAtSize = if (sizeOk) runCatching { video.getSupportedFrameRatesFor(size.width, size.height).upper }.getOrNull() else null,
                )
            }
    }

    fun choose(size: Resolution, rate: FrameRate, codec: VideoCodec = VideoCodec.H264): EncoderDecision =
        when (val d = EncoderChoice.choose(candidates(size, rate, codec), size.width, size.height, rate.label, codec)) {
            is EncoderDecision.Refuse -> EncoderDecision.Refuse(CodecPreference.prefix() + d.reason)
            else -> d
        }
}
