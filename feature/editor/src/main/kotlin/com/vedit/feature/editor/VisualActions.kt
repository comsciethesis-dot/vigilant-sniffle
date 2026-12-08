package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.LayerEdits
import com.vedit.core.model.timeline.LayerMove
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.ReplaceEdits
import com.vedit.core.model.timeline.SpeedEdits
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.timeline.VisualEdits
import com.vedit.core.model.visual.BackgroundKind
import com.vedit.core.model.visual.BlendMode
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.CropRect
import com.vedit.core.model.visual.FitMode
import com.vedit.core.model.visual.VisualGeometry
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.media.BlackBars
import kotlinx.coroutines.launch

/** Sub-levels of the clip tools (UI-05), each opened in place with the back arrow. */
enum class ClipLevel(val parent: ClipLevel? = null) {
    TRANSFORM, CROP, FLIP, OPACITY, CANVAS, SPEED, BLEND,
    /** Layer order (M3 Part B2): Bring forward, Send backward, Bring to front, Send to back. */
    LAYER,
    /** Text (TXT-01..TXT-06): the input field, and Font, Style (with its own sub-levels), Alignment, Presets. */
    TEXT_EDIT, FONT, STYLE, ALIGN, PRESETS,
    COLOR(STYLE), SIZE(STYLE), STROKE(STYLE), SHADOW(STYLE), BOX(STYLE),
    /** Subtitle cues (TXT-08, TXT-09): timing, and the track's position on the canvas. */
    TIMING, POSITION,
}

/** Crop shapes offered in the Crop level (VID-03); null sides mean Free. */
enum class CropAspect(val label: String, val w: Int?, val h: Int?) {
    FREE("Free", null, null), P9_16("9:16", 9, 16), L16_9("16:9", 16, 9), S1_1("1:1", 1, 1), P4_5("4:5", 4, 5),
}

/** Where picked media goes: the timeline at the playhead, as an overlay (VID-07), or into a clip (TL-14). */
sealed interface ImportTarget {
    data object Timeline : ImportTarget
    data object Overlay : ImportTarget
    data class Replace(val clipId: String) : ImportTarget
}

/** The timeline the preview draws: with a gesture's look not yet committed, and uncropped while cropping. */
object LiveLook {
    fun apply(m: ProjectManifest, live: Pair<String, ClipVisual>?, croppingClipId: String?, style: LiveStyle? = null, text: Pair<String, String>? = null): ProjectManifest {
        if (live == null && croppingClipId == null && style == null && text == null) return m
        var t = m.timeline
        if (text != null && text.second.isNotBlank()) t = (TextEdits.setText(t, text.first, text.second) as? EditResult.Applied)?.timeline ?: t
        if (style != null) {
            val r = when (val target = style.target) {
                is StyleTarget.Clips -> TextEdits.setStyle(t, target.ids) { style.style }
                is StyleTarget.SubtitleTrack -> TextEdits.setTrackStyle(t, target.trackId) { style.style }
            }
            t = (r as? EditResult.Applied)?.timeline ?: t
        }
        if (live != null) t = (VisualEdits.replaceVisual(t, live.first, live.second) as? EditResult.Applied)?.timeline ?: t
        if (croppingClipId != null && t.clip(croppingClipId)?.kind?.trackKind == TrackKind.VIDEO) {
            t = (VisualEdits.setVisual(t, listOf(croppingClipId)) { it.copy(crop = CropRect.FULL) } as? EditResult.Applied)?.timeline ?: t
        }
        return m.copy(timeline = t)
    }
}

/**
 * The editor's look, speed and overlay commands (M3 Part A). Every change is one pure edit in
 * `:core:model` applied through [EditorViewModel.edit], so each is one undo step; sliders and on-preview
 * gestures show their look live and commit once when released.
 */
class VisualActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val manifest get() = vm.session?.manifest?.value
    private val timeline: Timeline? get() = manifest?.timeline

    /** The one selected video or photo clip, or null. */
    fun selectedVisual(): Clip? {
        val t = timeline ?: return null
        val ids = VisualEdits.visualIds(t, view.selection)
        return ids.singleOrNull()?.let { t.clip(it) }
    }

    fun open(level: ClipLevel?) = vm.updateView { it.copy(clipLevel = level) }

    // ---- Live changes (gestures, sliders) ---------------------------------------------------------

    fun preview(clipId: String, look: ClipVisual) { vm.live.value = clipId to look.clamped() }

    /** The finger lifted: the live look becomes one undoable edit. */
    fun commitLive() {
        val (id, look) = vm.live.value ?: return
        val before = timeline?.clip(id)?.visual
        if (before != look) vm.edit { t, _ -> VisualEdits.replaceVisual(t, id, look) }
        vm.live.value = null
    }

    fun cancelLive() { vm.live.value = null }

    /** The look of [clipId] as the preview shows it now. */
    fun lookOf(clipId: String): ClipVisual? = vm.live.value?.takeIf { it.first == clipId }?.second ?: timeline?.clip(clipId)?.visual

    // ---- Buttons ------------------------------------------------------------------------------------

    private fun change(transform: (ClipVisual) -> ClipVisual) = vm.edit { t, _ -> VisualEdits.setVisual(t, view.selection, transform) }

    /** Layer order (M3 Part B2): one undoable move of the selected picture or text clip. */
    fun layer(move: LayerMove) {
        val clip = selectedVisual() ?: return
        vm.edit { t, _ -> LayerEdits.move(t, clip.id, move) }
    }

    fun rotate90() = vm.edit { t, _ -> VisualEdits.rotate90(t, view.selection) }
    fun resetTransform() = vm.edit { t, _ -> VisualEdits.resetTransform(t, view.selection) }
    fun setTransform(x: Double? = null, y: Double? = null, scale: Double? = null, rotation: Double? = null) =
        change { it.copy(x = x ?: it.x, y = y ?: it.y, scale = scale ?: it.scale, rotation = rotation ?: it.rotation) }
    fun flipHorizontal() = change { it.copy(flipH = !it.flipH) }
    fun flipVertical() = change { it.copy(flipV = !it.flipV) }
    fun setFit(fit: FitMode) = change { it.copy(fit = fit) }
    fun setBackground(kind: BackgroundKind, color: Long? = null) = change { it.copy(background = kind, backgroundColor = color ?: it.backgroundColor) }
    fun setBlend(mode: BlendMode) = change { it.copy(blend = mode) }

    /** A crop shape: the largest crop of that shape centred on the current one (Free: the whole picture). */
    fun chooseCropAspect(aspect: CropAspect) {
        vm.updateView { it.copy(cropAspect = aspect) }
        val clip = selectedVisual() ?: return
        val (w, h) = pictureSize(clip) ?: return
        val crop = VisualGeometry.presetCrop(w, h, aspect.w, aspect.h, clip.visual.crop)
        vm.edit { t, _ -> VisualEdits.setVisual(t, listOf(clip.id)) { it.copy(crop = crop) } }
    }

    fun resetCrop() {
        vm.updateView { it.copy(cropAspect = CropAspect.FREE) }
        change { it.copy(crop = CropRect.FULL) }
    }

    /** VID-19: samples the clip, finds uniform dark borders and crops them away, as one undoable edit. */
    fun autoCrop() {
        val clip = selectedVisual() ?: return vm.showMessage("Select a video or photo clip first.")
        val item = manifest?.media?.firstOrNull { it.id == clip.mediaId } ?: return
        if (item.id in vm.missing.value) return vm.showMessage("\"${item.displayName}\" is offline. Relink it first.")
        vm.busy.value = "Looking for black bars…"
        vm.launch {
            val found = try {
                BlackBars.detect(vm.context, item, clip)
            } catch (e: Exception) {
                vm.busy.value = null
                return@launch vm.showMessage("Auto-crop couldn't read \"${item.displayName}\": ${e.message ?: e.javaClass.simpleName}")
            }
            vm.busy.value = null
            if (found == null) return@launch vm.showInfo("No black bars found in \"${item.displayName}\".")
            vm.updateView { it.copy(cropAspect = CropAspect.FREE) }
            if (vm.edit { t, _ -> VisualEdits.setVisual(t, listOf(clip.id)) { it.copy(crop = found) } }) {
                vm.showInfo("Cropped the black bars. Undo puts them back.")
            }
        }
    }

    // ---- Speed and freeze (VID-09, VID-10) ----------------------------------------------------------

    fun setSpeed(percent: Int) {
        val clip = selectedMoving() ?: return
        vm.edit { t, fm -> SpeedEdits.setSpeed(t, fm, clip.id, percent, clip.keepPitch) }
    }

    fun setKeepPitch(on: Boolean) {
        val clip = selectedMoving() ?: return
        vm.edit { t, _ -> SpeedEdits.setKeepPitch(t, clip.id, on) }
    }

    fun freeze() {
        val t = timeline ?: return
        val id = view.selection.firstOrNull { t.clip(it)?.kind == ClipKind.VIDEO } ?: return vm.showMessage("Select a video clip to freeze a frame of.")
        if (vm.edit { tl, fm -> SpeedEdits.freeze(tl, fm, id, view.playheadUs) }) vm.showInfo("Added a 3-second freeze frame. Trim it to change its length.")
    }

    /** The selected clip that has a speed: a video or audio clip, not a photo or freeze frame. */
    fun selectedMoving(): Clip? {
        val t = timeline ?: return null
        return view.selection.mapNotNull { t.clip(it) }.firstOrNull { it.isMoving }
    }

    // ---- Overlay and replace (VID-07, TL-14) --------------------------------------------------------

    /** Places picked media as overlays at the playhead, one after another, or into the clip being replaced. */
    internal fun placePicked(items: List<MediaItem>, target: ImportTarget) {
        val sources = items.map { MediaSource(it.id, it.type, it.metadata.durationUs, it.hasUsableAudio) }
        when (target) {
            ImportTarget.Overlay -> {
                val at = view.playheadUs
                val ok = vm.edit { t, fm ->
                    var current = t
                    var start = fm.timeOf(fm.frameOf(at))
                    val added = mutableSetOf<String>()
                    for (s in sources) {
                        when (val r = ClipPlacement.addOverlay(current, fm, s, start)) {
                            is EditResult.Rejected -> return@edit r
                            is EditResult.Applied -> {
                                current = r.timeline
                                added += r.selection.orEmpty()
                                start = r.selection.orEmpty().mapNotNull { current.clip(it)?.endUs }.maxOrNull() ?: start
                            }
                        }
                    }
                    EditResult.Applied(current, added.filter { current.clip(it)?.kind?.trackKind == TrackKind.VIDEO }.toSet())
                }
                if (ok) vm.showInfo("Added as an overlay. Drag, pinch or rotate it on the preview.")
            }
            is ImportTarget.Replace -> {
                val s = sources.first()
                if (vm.edit { t, fm -> ReplaceEdits.replace(t, fm, target.clipId, s) }) vm.showInfo("Replaced with \"${items.first().displayName}\".")
            }
            ImportTarget.Timeline -> Unit
        }
    }

    /** Upright picture size of [clip]'s media, or null when unknown. */
    fun pictureSize(clip: Clip): Pair<Int, Int>? {
        val m = manifest?.media?.firstOrNull { it.id == clip.mediaId }?.metadata ?: return null
        val w = m.width ?: return null
        val h = m.height ?: return null
        return VisualGeometry.upright(w, h, m.rotationDegrees)
    }
}
