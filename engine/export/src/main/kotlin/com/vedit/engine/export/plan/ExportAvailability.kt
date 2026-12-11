package com.vedit.engine.export.plan

import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ExportOptions
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.FrameRate
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.Resolution
import com.vedit.core.model.VideoCodec

/** Which choices the export sheet offers, and why some are disabled (EXP-06, EXP-07, EXP-10). */
data class ExportChoices(
    /** Every resolution class with its output size and, when it can't be used, the reason. */
    val resolutions: List<Choice<ExportResolution>>,
    /** Every frame rate (the project's own included) and, when it can't be used, the reason. */
    val frameRates: List<Choice<FrameRate>>,
    /** H.264 and HEVC at the selected size and rate, and why one can't be used (EXP-08). */
    val codecs: List<Choice<VideoCodec>> = emptyList(),
) {
    data class Choice<T>(val value: T, val size: Resolution?, val disabledReason: String?)
}

/**
 * Turns the device's encoders, as `MediaCodecList` reports them at run time, into enabled and disabled
 * choices. A resolution is checked at the selected frame rate, a frame rate at the selected resolution,
 * so a combination the encoder can't make is never offered silently.
 */
object ExportAvailability {
    fun of(
        settings: ProjectSettings,
        selected: ExportOptions,
        candidates: (Resolution, FrameRate, VideoCodec) -> List<EncoderCandidate>,
    ): ExportChoices {
        val codec = selected.codec
        val selectedSize = ExportPlanner.outputSize(settings, selected.resolution)
        val resolutions = ExportResolution.entries.map { res ->
            val size = ExportPlanner.outputSize(settings, res)
            ExportChoices.Choice(res, size, refusal(candidates(size, selected.frameRate, codec), size, selected.frameRate, codec))
        }
        val rates = ExportDefaults.frameRateChoices(settings.frameRate).map { rate ->
            ExportChoices.Choice(rate, null, refusal(candidates(selectedSize, rate, codec), selectedSize, rate, codec))
        }
        val codecs = VideoCodec.entries.map { c ->
            ExportChoices.Choice(c, null, refusal(candidates(selectedSize, selected.frameRate, c), selectedSize, selected.frameRate, c))
        }
        return ExportChoices(resolutions, rates, codecs)
    }

    private fun refusal(c: List<EncoderCandidate>, size: Resolution, rate: FrameRate, codec: VideoCodec): String? =
        (EncoderChoice.choose(c, size.width, size.height, rate.label, codec) as? EncoderDecision.Refuse)?.reason
}
