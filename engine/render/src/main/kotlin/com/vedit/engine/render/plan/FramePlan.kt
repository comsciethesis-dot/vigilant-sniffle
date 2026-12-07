package com.vedit.engine.render.plan

import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

/** One picture to draw at a moment of the timeline. */
data class VisualLayer(
    val clipId: String,
    val trackId: String,
    val media: MediaItem,
    val kind: ClipKind,
    /** Source time to show; always 0 for photos. */
    val sourceUs: Long,
    val clipStartUs: Long,
    val clipEndUs: Long,
    /**
     * Placement worked out from the file's recorded size, or null if the size is unknown until it is
     * decoded. Photos are placed upright (their EXIF rotation is applied when they are decoded).
     */
    val placement: Placement?,
    /** True if nothing below shows through: videos, and photo formats without transparency. */
    val opaque: Boolean,
)

/** A clip that should be visible but can't be drawn, and why (DEV-04, MED-09). */
data class LayerProblem(val clipId: String, val mediaName: String, val reason: String)

/** What the compositor draws at [timeUs]: [layers] bottom to top over black, and what it can't draw. */
data class FramePlan(
    val timeUs: Long,
    val layers: List<VisualLayer>,
    val problems: List<LayerProblem>,
    /** Clips under the playhead that are skipped because an opaque full-canvas layer above hides them. */
    val coveredClipIds: List<String>,
)

/**
 * Decides what is visible at a moment of the timeline (PRV-01). Pure, so preview and export make the
 * same choices and the rules are unit-tested:
 *
 * - Video tracks composite top over bottom; the timeline lists the upper track first.
 * - Hidden tracks are skipped (TL-04). Audio tracks have no picture.
 * - Every visual clip is fit and centred on the canvas over black ([Fit]), honouring rotation.
 * - A layer completely covered by an opaque full-canvas layer above it is not decoded at all, which
 *   saves the decoder budget.
 * - Missing or unplayable media is reported, never drawn as something else.
 */
object FramePlanner {
    fun plan(
        t: Timeline,
        media: Map<String, MediaItem>,
        canvas: Resolution,
        timeUs: Long,
        unavailable: Map<String, String> = emptyMap(),
    ): FramePlan {
        val topDown = mutableListOf<VisualLayer>()
        val problems = mutableListOf<LayerProblem>()
        val covered = mutableListOf<String>()
        var hidden = false
        for (track in t.tracks) {
            if (track.kind != TrackKind.VIDEO || track.hidden) continue
            val clip = track.clips.firstOrNull { it.covers(timeUs) } ?: continue
            if (hidden) {
                covered += clip.id
                continue
            }
            val item = media[clip.mediaId]
            if (item == null) {
                problems += LayerProblem(clip.id, "Unknown media", "The clip refers to media that is not in this project.")
                continue
            }
            val reason = unavailable[item.id]
            if (reason != null) {
                problems += LayerProblem(clip.id, item.displayName, reason)
                continue
            }
            val layer = layerFor(track.id, clip, item, canvas, timeUs)
            topDown += layer
            if (layer.opaque && layer.placement?.coversCanvas(canvas.width, canvas.height) == true) hidden = true
        }
        return FramePlan(timeUs, topDown.asReversed(), problems, covered)
    }

    /**
     * Visual clips that begin in `(fromUs, untilUs]` on visible tracks, at their first frame, so the
     * preview can open their decoders before playback reaches them.
     */
    fun upcoming(
        t: Timeline,
        media: Map<String, MediaItem>,
        canvas: Resolution,
        fromUs: Long,
        untilUs: Long,
        unavailable: Map<String, String> = emptyMap(),
    ): List<VisualLayer> = t.tracks.asSequence()
        .filter { it.kind == TrackKind.VIDEO && !it.hidden }
        .flatMap { track -> track.clips.asSequence().filter { it.startUs in (fromUs + 1)..untilUs }.map { track.id to it } }
        .mapNotNull { (trackId, clip) ->
            val item = media[clip.mediaId]?.takeIf { it.id !in unavailable } ?: return@mapNotNull null
            layerFor(trackId, clip, item, canvas, clip.startUs)
        }
        .toList()

    private fun layerFor(trackId: String, clip: Clip, item: MediaItem, canvas: Resolution, timeUs: Long): VisualLayer {
        val m = item.metadata
        val isPhoto = clip.kind == ClipKind.IMAGE
        val width = m.width
        val height = m.height
        val placement = if (width != null && height != null && width > 0 && height > 0) {
            if (isPhoto) {
                // Photos are decoded upright, so place their oriented size with no further rotation.
                val sideways = Fit.normalizeRotation(m.rotationDegrees) % 180 != 0
                Fit.place(if (sideways) height else width, if (sideways) width else height, 0, canvas.width, canvas.height)
            } else {
                Fit.place(width, height, m.rotationDegrees, canvas.width, canvas.height)
            }
        } else {
            null
        }
        return VisualLayer(
            clipId = clip.id,
            trackId = trackId,
            media = item,
            kind = clip.kind,
            sourceUs = clip.sourceTimeAt(timeUs),
            clipStartUs = clip.startUs,
            clipEndUs = clip.endUs,
            placement = placement,
            opaque = item.type == MediaType.VIDEO || m.container.uppercase() in OPAQUE_IMAGE_CONTAINERS,
        )
    }

    /** Image formats that can't carry transparency. */
    private val OPAQUE_IMAGE_CONTAINERS = setOf("JPEG", "JPG")
}
