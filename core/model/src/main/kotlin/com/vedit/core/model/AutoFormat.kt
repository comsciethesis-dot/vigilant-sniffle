package com.vedit.core.model

/**
 * The automatic format of a new project (PRJ-01, Milestone 2 Part D): no setup screen, so the
 * resolution class and frame rate come from the first video the owner picked.
 *
 * - Resolution class: the video's short side (rotation doesn't change it) snapped to the nearest of
 *   720, 1080, 1440 and 2160; a tie goes to the larger class, so detail is never thrown away.
 * - Frame rate: the video's reported rate snapped to the nearest of [FrameRate.PRESETS] (23.976, 24,
 *   25, 29.97, 30, 50, 59.94, 60).
 * - Photos only, or a video whose rate isn't reported: 1080p and/or 30 fps ([FALLBACK_SHORT_SIDE],
 *   [FALLBACK_RATE]).
 * - Aspect: Original takes the shape of the first video or photo ([CanvasRules]); a fixed default
 *   aspect from Settings is kept.
 */
object AutoFormat {
    const val FALLBACK_SHORT_SIDE = 1080
    val FALLBACK_RATE: FrameRate = FrameRate.FPS_30

    /** [width]×[height]'s short side snapped to the nearest preset class; ties go to the larger. */
    fun shortSideClass(width: Int, height: Int): Int {
        val short = minOf(width, height)
        return Resolution.SHORT_SIDE_PRESETS.minWith(compareBy<Int> { kotlin.math.abs(it - short) }.thenByDescending { it })
    }

    /** [fps] snapped to the nearest preset rate, or null if it isn't reported. Display-only input; never timeline maths. */
    fun nearestRate(fps: Double?): FrameRate? {
        if (fps == null || fps.isNaN() || fps <= 0.0) return null
        return FrameRate.PRESETS.minBy { kotlin.math.abs(it.approximateFps - fps) }
    }

    /** Why the automatic format is what it is, for the log and the tests. */
    data class Choice(val settings: ProjectSettings, val fromMediaId: String?, val rateReported: Boolean)

    /**
     * Settings for a new project made from [picked], in the order the owner picked them, starting from
     * [base] (the Settings default aspect). The first video decides the size class and rate.
     */
    fun forNewProject(base: ProjectSettings, picked: List<MediaItem>): Choice {
        val video = picked.firstOrNull { it.type == MediaType.VIDEO && (it.metadata.width ?: 0) > 0 && (it.metadata.height ?: 0) > 0 }
        val shortSide = video?.let { shortSideClass(it.metadata.width!!, it.metadata.height!!) } ?: FALLBACK_SHORT_SIDE
        val reported = video?.let { nearestRate(it.metadata.frameRate) }
        val rate = reported ?: FALLBACK_RATE
        val aspect = if (base.originalAspect) {
            picked.firstNotNullOfOrNull { CanvasRules.aspectOf(it) } ?: base.aspectRatio
        } else {
            base.aspectRatio
        }
        return Choice(ProjectSettings.of(aspect, shortSide, rate, base.originalAspect, base.backgroundColor), video?.id, reported != null)
    }
}
