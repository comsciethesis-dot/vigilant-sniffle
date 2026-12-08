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

/** What the owner picks in the export sheet. */
data class ExportOptions(val resolution: ExportResolution, val frameRate: FrameRate, val quality: ExportQuality)

/**
 * Export defaults from Settings (SET-06). Null [resolution] or [frameRate] means "same as the project".
 */
data class ExportDefaults(
    val resolution: ExportResolution? = null,
    val frameRate: FrameRate? = null,
    val quality: ExportQuality = ExportQuality.AUTO,
    val location: ExportLocation = ExportLocation.GALLERY,
) {
    /** The sheet's starting options for a project with [settings]. */
    fun optionsFor(settings: ProjectSettings): ExportOptions = ExportOptions(
        resolution = resolution ?: ExportResolution.nearest(settings.resolution.shortSide),
        frameRate = frameRate ?: settings.frameRate,
        quality = quality,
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
