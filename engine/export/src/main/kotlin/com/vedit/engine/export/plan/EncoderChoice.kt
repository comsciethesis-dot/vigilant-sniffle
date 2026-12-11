package com.vedit.engine.export.plan

import com.vedit.core.model.VideoCodec

/** One H.264 or HEVC encoder of this device, as MediaCodecList describes it for the requested frame. */
data class EncoderCandidate(
    val name: String,
    val hardware: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    /** The encoder accepts this width and height. */
    val sizeSupported: Boolean,
    /** The encoder accepts this width and height at the frame rate. */
    val rateSupported: Boolean,
    /** The highest frame rate the encoder reports for this size, when it accepts the size (EXP-10). */
    val maxFpsAtSize: Double? = null,
)

sealed interface EncoderDecision {
    data class Use(val name: String, val hardware: Boolean) : EncoderDecision
    data class Refuse(val reason: String) : EncoderDecision
}

/**
 * Which H.264 encoder makes the export (EXP-01, DEV-04), decided from what the device reports at run
 * time: a hardware encoder that supports the size and frame rate, otherwise a software one that does
 * (the GT 50 Pro's software encoders stop at 1808 px, so 1080p needs hardware), otherwise a refusal that
 * says what each encoder supports. Never a different size or rate than the project's.
 */
object EncoderChoice {
    fun choose(candidates: List<EncoderCandidate>, width: Int, height: Int, fpsLabel: String, codec: VideoCodec = VideoCodec.H264): EncoderDecision {
        val name = codec.label
        val ok = candidates.filter { it.sizeSupported && it.rateSupported }
        ok.firstOrNull { it.hardware }?.let { return EncoderDecision.Use(it.name, true) }
        ok.firstOrNull()?.let { return EncoderDecision.Use(it.name, false) }
        if (candidates.isEmpty()) return EncoderDecision.Refuse("This device has no $name encoder.")
        val details = candidates.joinToString("; ") { c ->
            val kind = if (c.hardware) "hardware" else "software"
            val why = if (!c.sizeSupported) "supports up to ${c.maxWidth}×${c.maxHeight}, not ${width}×$height" else "can't encode ${width}×$height at $fpsLabel fps"
            "${c.name} ($kind) $why"
        }
        return EncoderDecision.Refuse("This device can't encode ${width}×$height at $fpsLabel fps in $name: $details.")
    }

    /**
     * What the chosen encoder [name] can do, said before the export starts (EXP-10): "up to 3840×2160; up to 60 fps
     * at 1080×1920". Null when [name] isn't among [candidates].
     */
    fun limits(candidates: List<EncoderCandidate>, name: String, width: Int, height: Int): String? {
        val c = candidates.firstOrNull { it.name == name } ?: return null
        val fps = c.maxFpsAtSize?.let { "; up to ${kotlin.math.floor(it + 0.01).toInt()} fps at ${width}×$height" } ?: ""
        return "up to ${c.maxWidth}×${c.maxHeight}$fps"
    }
}
