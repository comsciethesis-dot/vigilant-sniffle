package com.vedit.engine.render.plan

import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.BackgroundKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.LayerGeometry
import com.vedit.core.model.visual.VisualGeometry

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
    /** How the clip is drawn (VID-02..VID-08). */
    val visual: ClipVisual = ClipVisual.DEFAULT,
    /** Where the clip lands on the canvas, from its recorded size and [visual]; null if the size is unknown. */
    val geometry: LayerGeometry? = null,
) {
    /**
     * True if nothing below this layer can show: a background fills the canvas, or the picture is opaque,
     * at full opacity, normally blended and covers the whole canvas.
     */
    fun hidesBelow(canvasWidth: Int, canvasHeight: Int): Boolean =
        visual.background != BackgroundKind.NONE ||
            (opaque && visual.opacity >= 1.0 && visual.blend == BlendMode.NORMAL && geometry?.coversCanvas(canvasWidth, canvasHeight) == true)
}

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
 * - Every visual clip is placed by its look ([ClipVisual], [VisualGeometry]): cropped, fitted or
 *   filling the canvas, then scaled, rotated and moved; the file's rotation is honoured.
 * - A layer completely hidden by a layer above it ([VisualLayer.hidesBelow]: an opaque full-canvas
 *   picture, or a background) is not decoded at all, which saves the decoder budget.
 * - Missing or unplayable media is reported, never drawn as something else.
 */
object FramePlanner {
    fun plan(
        t: Timeline,
        media: Map<String, MediaItem>,
        canvas: Resolution,
        timeUs: Long,
        unavailable: Map<String, String> = emptyMap(),
        /** Tracks whose picture an effect moves, so they never hide what is below ([EffectPlanner.revealing]). */
        revealing: Set<String> = emptySet(),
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
            if (track.id !in revealing && layer.hidesBelow(canvas.width, canvas.height)) hidden = true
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
        // The look at this moment, keyframes evaluated (KF-01): the one place pictures get their animation.
        val look = clip.visualAt(timeUs)
        val geometry = if (width != null && height != null && width > 0 && height > 0) {
            val (uw, uh) = VisualGeometry.upright(width, height, m.rotationDegrees)
            VisualGeometry.layer(uw, uh, canvas.width, canvas.height, look)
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
            visual = look,
            geometry = geometry,
        )
    }

    /** Image formats that can't carry transparency. */
    private val OPAQUE_IMAGE_CONTAINERS = setOf("JPEG", "JPG")
}
