package com.vedit.engine.render.plan

import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ColorClips
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.transition.ActiveTransition
import com.vedit.core.model.transition.Transitions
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
    /** Set while the clip is one side of a transition under the playhead (FX-08). */
    val transition: TransitionSide? = null,
    /** A colour clip's colour (PRJ-23), opaque ARGB; null for media. */
    val color: Int? = null,
    /** FX-15: the media's packed alpha is the person matte for body effects; the whole picture is drawn. */
    val bodyMatte: Boolean = false,
    /** The media has a packed alpha (AI-06 cut-out or FX-15 body matte), which body effects read. */
    val hasMatte: Boolean = false,
    /** FX-16: the clip's tracked pose, which pose effects read ([PoseUniforms]); null when not tracked. */
    val pose: com.vedit.core.model.timeline.PoseRef? = null,
) {
    /**
     * True if nothing below this layer can show: a background fills the canvas, or the picture is opaque,
     * at full opacity, normally blended and covers the whole canvas.
     */
    fun hidesBelow(canvasWidth: Int, canvasHeight: Int): Boolean = transition == null && (
        visual.background != BackgroundKind.NONE ||
            (opaque && visual.opacity >= 1.0 && visual.blend == BlendMode.NORMAL && geometry?.coversCanvas(canvasWidth, canvasHeight) == true))
}

/**
 * One side of a transition (FX-08): the outgoing ([incoming] false) or incoming clip of [active]. While a transition
 * plays, its track never hides what is below it: a fade, a slide or a zoom may let the lower layers show.
 */
data class TransitionSide(val active: ActiveTransition, val incoming: Boolean) {
    /** The same for both sides of one transition. */
    val key: String get() = active.transition.fromClipId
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
 * - During a transition (FX-08) both of its clips are layers of their track, the outgoing one first, marked with
 *   their [TransitionSide]; the compositor mixes them.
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
            // A transition under the playhead (FX-08): both clips are drawn, the outgoing one first.
            val tr = Transitions.active(track, timeUs)
            if (tr != null) {
                if (hidden) {
                    covered += tr.placed.from.id
                    covered += tr.placed.to.id
                    continue
                }
                for ((clip, incoming) in listOf(tr.placed.to to true, tr.placed.from to false)) {
                    val item = pictureOf(clip, media, canvas)
                    val reason = if (item == null) null else unavailable[item.id]
                    when {
                        item == null -> problems += LayerProblem(clip.id, "Unknown media", "The clip refers to media that is not in this project.")
                        reason != null -> problems += LayerProblem(clip.id, item.displayName, reason)
                        else -> topDown += layerFor(track.id, clip, item, canvas, timeUs)
                            .copy(sourceUs = Transitions.sideSourceUs(tr.placed, clip, timeUs), transition = TransitionSide(tr, incoming))
                    }
                }
                continue
            }
            val clip = track.clips.firstOrNull { it.covers(timeUs) } ?: continue
            if (hidden) {
                covered += clip.id
                continue
            }
            val item = pictureOf(clip, media, canvas)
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
        .flatMap { track -> track.clips.asSequence().map { track to it }.filter { (tr, c) -> Transitions.visibleFromUs(tr, c) in (fromUs + 1)..untilUs } }
        .mapNotNull { (track, clip) ->
            val item = pictureOf(clip, media, canvas)?.takeIf { it.id !in unavailable } ?: return@mapNotNull null
            val from = Transitions.visibleFromUs(track, clip)
            val layer = layerFor(track.id, clip, item, canvas, from)
            // The frame the transition into it starts on (a split's incoming side starts on its own first frame).
            Transitions.placed(track).firstOrNull { it.to.id == clip.id }?.let { p -> layer.copy(sourceUs = Transitions.sideSourceUs(p, clip, from)) } ?: layer
        }
        .toList()

    /** The media [clip] shows: its project media item, or for a colour clip (PRJ-23) its canvas-sized picture. */
    private fun pictureOf(clip: Clip, media: Map<String, MediaItem>, canvas: Resolution): MediaItem? =
        if (clip.kind == ClipKind.COLOR) ColorClips.pictureOf(clip, canvas) else media[clip.mediaId]

    private fun layerFor(trackId: String, clip: Clip, item: MediaItem, canvas: Resolution, timeUs: Long): VisualLayer {
        val m = item.metadata
        val isPhoto = clip.kind == ClipKind.IMAGE || clip.kind == ClipKind.COLOR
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
        // The look at this moment, keyframes evaluated (KF-01) and stabilization applied (VID-16): the one place pictures get their animation.
        val upright = if (width != null && height != null && width > 0 && height > 0) VisualGeometry.upright(width, height, m.rotationDegrees) else null
        val look = clip.shownAt(timeUs, upright?.let { (uw, uh) -> uw.toDouble() / uh })
        val geometry = if (upright != null) {
            val (uw, uh) = upright
            VisualGeometry.layer(uw, uh, canvas.width, canvas.height, look)
        } else {
            null
        }
        return VisualLayer(
            clipId = clip.id,
            trackId = trackId,
            media = item,
            kind = clip.kind,
            // Outside the clip only during a transition: footage past its edges, or its edge frame held.
            sourceUs = if (clip.covers(timeUs)) clip.sourceTimeAt(timeUs) else Transitions.sourceUs(clip, timeUs),
            clipStartUs = clip.startUs,
            clipEndUs = clip.endUs,
            placement = placement,
            // A mask (VID-12) or a packed alpha (AI-06) lets what is below show through; a body matte (FX-15) is not
            // transparency: the whole picture is drawn. A colour clip is always opaque (PRJ-23).
            opaque = look.mask == null && ((item.type == MediaType.VIDEO && (m.packedAlpha == null || clip.bodyMatte)) ||
                m.container.uppercase() in OPAQUE_IMAGE_CONTAINERS || clip.kind == ClipKind.COLOR),
            visual = look,
            geometry = geometry,
            color = clip.color,
            bodyMatte = clip.bodyMatte && m.packedAlpha != null,
            hasMatte = m.packedAlpha != null,
            pose = clip.pose,
        )
    }

    /** Image formats that can't carry transparency. */
    private val OPAQUE_IMAGE_CONTAINERS = setOf("JPEG", "JPG")
}
