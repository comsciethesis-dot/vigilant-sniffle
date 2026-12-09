package com.vedit.feature.effects

import com.vedit.core.model.AspectRatio
import com.vedit.core.model.CanvasRules
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.media.ProbeResult
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.RenderSnapshot

/**
 * "Try on my video" (UI-07): a timeline that exists only in memory, with the picked video or photo and one effect clip
 * over all of it, drawn by the same Compositor.renderFrame as the editor. The file is not imported, not added to any
 * project, and no permission to it is kept.
 */
object TryOn {
    const val MEDIA_ID = "try-on"
    /** The preview's short side: enough for the screen, light on the decoder. */
    const val SHORT_SIDE = 720
    private val RATE = FrameRate(30, 1)

    /** How long a photo plays in the try-on loop. */
    const val PHOTO_US = 3_000_000L

    /** The picked video or photo as a media item, or the reason it can't be tried. */
    fun item(uri: String, probe: ProbeResult): Result<MediaItem> = when (probe) {
        is ProbeResult.Unsupported -> Result.failure(IllegalArgumentException("\"${probe.displayName}\" can't be used: ${probe.reason}"))
        is ProbeResult.Supported -> when {
            probe.type == MediaType.AUDIO -> Result.failure(IllegalArgumentException("\"${probe.displayName}\" is a sound file. Pick a video or a photo."))
            probe.type == MediaType.VIDEO && (probe.metadata.durationUs ?: 0) <= 0 -> Result.failure(IllegalArgumentException("\"${probe.displayName}\" has no known length."))
            else -> Result.success(MediaItem(MEDIA_ID, uri, probe.displayName, probe.type, probe.metadata, probe.fingerprint, 0L))
        }
    }

    /** The video with effect [effectId] over all of it, on a canvas of the video's shape; or the reason it can't be built. */
    fun snapshot(item: MediaItem, effectId: String): Result<RenderSnapshot> {
        val fm = FrameMath(RATE)
        val placed = ClipPlacement.addMedia(Timeline(), fm, MediaSource(item.id, item.type, item.metadata.durationUs, false), 0, imageDurationUs = PHOTO_US)
        val t = (placed as? EditResult.Applied)?.timeline ?: return Result.failure(IllegalStateException((placed as EditResult.Rejected).reason))
        val clip = t.allClips().map { it.second }.first()
        val withFx = when (val r = EffectEdits.addOnClip(t, clip.id, effectId)) {
            is EditResult.Applied -> r.timeline
            is EditResult.Rejected -> return Result.failure(IllegalStateException(r.reason))
        }
        val canvas = Resolution.forAspect(CanvasRules.aspectOf(item) ?: AspectRatio.LANDSCAPE_16_9, SHORT_SIDE)
        return Result.success(RenderSnapshot(withFx, RenderProject(mapOf(item.id to item), canvas, emptyMap())))
    }

    /** Length of the try-on loop. */
    fun durationUs(snapshot: RenderSnapshot): Long = snapshot.timeline.durationUs
}
