package com.vedit.core.model

/** Export resolution classes (EXP-06): the short side of the output; the long side follows the project's aspect. */
enum class ExportResolution(val shortSide: Int, val label: String) {
    P720(720, "720p"),
    P1080(1080, "1080p"),
    P1440(1440, "2K"),
    P2160(2160, "4K");

    companion object {
        /** The class whose short side is nearest to [shortSide]; ties go to the larger. */
        fun nearest(shortSide: Int): ExportResolution =
            entries.minWith(compareBy<ExportResolution> { kotlin.math.abs(it.shortSide - shortSide) }.thenByDescending { it.shortSide })
    }
}

/** Export quality (EXP-09). Auto follows the source bitrate; the others use fixed tables (DECISIONS.md). */
enum class ExportQuality(val label: String) {
    AUTO("Auto"),
    SMALLER("Smaller"),
    STANDARD("Standard"),
    HIGH("High"),
}

/** Where a finished export goes by default (SET-06). */
enum class ExportLocation(val label: String) {
    /** MediaStore, Movies/VEDIT Studio: shows in the gallery, no permission needed. */
    GALLERY("Gallery"),
    /** The system Create document picker, every time. */
    CHOOSE("Choose each time"),
}

/**
 * The video codec of an export (EXP-08). HEVC needs about [HEVC_BITRATE_SHARE] of H.264's bitrate for the same
 * picture (DECISIONS.md), so its bitrates are that share of the H.264 tables. Offered only where the device has an
 * encoder for it at the chosen size and rate.
 */
enum class VideoCodec(val label: String, val mime: String) {
    H264("H.264", "video/avc"),
    HEVC("HEVC (H.265)", "video/hevc");

    companion object {
        const val HEVC_BITRATE_SHARE = 0.6
    }
}

/** What an export makes (EXP-13): a video, or the sound alone as AAC in M4A or 16-bit PCM in WAV. */
enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    MP4("Video (MP4)", "mp4", "video/mp4"),
    M4A("Sound only (M4A)", "m4a", "audio/mp4"),
    WAV("Sound only (WAV)", "wav", "audio/wav");

    val audioOnly: Boolean get() = this != MP4
}

/** Which part of the timeline is exported (EXP-12). */
enum class ExportRangeKind(val label: String) {
    WHOLE("Whole timeline"),
    /** From the in point to the out point (TL-21); either may be missing (start or end of the timeline). */
    IN_OUT("In to out"),
    /** From the start of the first selected clip to the end of the last. */
    SELECTION("Selected clips"),
}

/** What the owner picks in the export sheet. */
data class ExportOptions(
    val resolution: ExportResolution,
    val frameRate: FrameRate,
    val quality: ExportQuality,
    val codec: VideoCodec = VideoCodec.H264,
    val format: ExportFormat = ExportFormat.MP4,
    val range: ExportRangeKind = ExportRangeKind.WHOLE,
)

/**
 * Export defaults from Settings (SET-06). Null [resolution] or [frameRate] means "same as the project".
 */
data class ExportDefaults(
    val resolution: ExportResolution? = null,
    val frameRate: FrameRate? = null,
    val quality: ExportQuality = ExportQuality.AUTO,
    val location: ExportLocation = ExportLocation.GALLERY,
    /** Default video codec (SET-06, EXP-08). */
    val codec: VideoCodec = VideoCodec.H264,
) {
    /** The sheet's starting options for a project with [settings]. */
    fun optionsFor(settings: ProjectSettings): ExportOptions = ExportOptions(
        resolution = resolution ?: ExportResolution.nearest(settings.resolution.shortSide),
        frameRate = frameRate ?: settings.frameRate,
        quality = quality,
        codec = codec,
    )

    companion object {
        /** Frame rates offered for export (EXP-07); the project's own rate is added when it isn't one of them. */
        val FRAME_RATES: List<FrameRate> = listOf(FrameRate.FPS_24, FrameRate.FPS_25, FrameRate.FPS_30, FrameRate.FPS_50, FrameRate.FPS_60)

        /** [FRAME_RATES] plus [project]'s rate (for example 29.97), in ascending order. */
        fun frameRateChoices(project: FrameRate): List<FrameRate> =
            if (FRAME_RATES.any { it.isEquivalentTo(project) }) FRAME_RATES
            else (FRAME_RATES + project).sortedBy { it.approximateFps }
    }
}
