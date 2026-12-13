package com.vedit.core.model

import kotlinx.serialization.Serializable

/** Output settings of a project. The resolution always matches the aspect ratio. */
@Serializable
data class ProjectSettings(
    val aspectRatio: AspectRatio,
    val resolution: Resolution,
    val frameRate: FrameRate,
    /**
     * "Original" (PRJ-01): the canvas takes the aspect ratio of the first video or photo added to the
     * project, honouring rotation. Until then [aspectRatio] is a placeholder. Added in 0.2.0-m2c; older
     * manifests read it as false, so their canvas is unchanged.
     */
    val originalAspect: Boolean = false,
    /**
     * The canvas colour (PRJ-22), opaque ARGB: what shows wherever nothing is drawn (no clip, a gap, a clip made
     * smaller), in the preview and the export. Schema 21; older projects are migrated to black, as they always were.
     */
    val backgroundColor: Int = CanvasColor.BLACK,
) {
    /** The same resolution class (short side) and frame rate on a canvas of [aspect]. */
    fun withAspect(aspect: AspectRatio, original: Boolean = false): ProjectSettings =
        copy(aspectRatio = aspect, resolution = Resolution.forAspect(aspect, resolution.shortSide), originalAspect = original)

    companion object {
        fun of(aspect: AspectRatio, shortSide: Int, frameRate: FrameRate, original: Boolean = false, backgroundColor: Int = CanvasColor.BLACK): ProjectSettings =
            ProjectSettings(aspect, Resolution.forAspect(aspect, shortSide), frameRate, original, CanvasColor.opaque(backgroundColor))

        val DEFAULT: ProjectSettings = of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30)
    }
}
