package com.vedit.core.model

import kotlinx.serialization.Serializable

/** Output settings of a project. The resolution always matches the aspect ratio. */
@Serializable
data class ProjectSettings(
    val aspectRatio: AspectRatio,
    val resolution: Resolution,
    val frameRate: FrameRate,
) {
    companion object {
        fun of(aspect: AspectRatio, shortSide: Int, frameRate: FrameRate): ProjectSettings =
            ProjectSettings(aspect, Resolution.forAspect(aspect, shortSide), frameRate)

        val DEFAULT: ProjectSettings = of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30)
    }
}
