package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.KeyframeEdits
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
    /** Rotate, Mirror and Advanced (M3 Part C2); Advanced opens [TransformPanel]. */
    TRANSFORM,
    /** A colour clip's colour (PRJ-23): the swatches. */
    CLIP_COLOUR,
    /** Scale X and Scale Y (KF-03), moved out of Transform in M3 Part C2. */
    STRETCH,
    CROP, FLIP, OPACITY, CANVAS, SPEED, BLEND,
    /** Layer order (M3 Part B2): Bring forward, Send backward, Bring to front, Send to back. */
    LAYER,
    /** Text (TXT-01..TXT-06): the text sheet, with its field and the Fonts, Styles and Presets tabs (M3 Part B2). */
    TEXT_EDIT,
    /** Subtitle cues (TXT-08, TXT-09): timing, and the track's position on the canvas. */
    TIMING, POSITION,
    /** Channels (AUD-06): Stereo, Mono mix, Left only, Right only. */
    CHANNELS,
    /** Cut pauses (AI-04): the pauses found in a clip, by length, and Cut. */
    PAUSES,
    /** Auto captions with a multilingual Whisper (AI-03): Auto and one tool per language. */
    CAPTIONS,
    /** Shape masks (VID-12): the shapes, Invert, and the mask's size, place, turn and soft edge. */
    MASK,
    /** Scene detection (VID-13): the scene changes found in a clip, with Split and Mark. */
    SCENES,
    /** Stabilization (VID-16): Off, Low, Medium, High. */
    STABILIZE,
    /** Highlights (AI-13): Keep N s for a few lengths, and Mark. */
    HIGHLIGHTS,
    /** Speed ramps (VID-14): the curve, its points, None and the ramp shapes; opened from Speed. */
    CURVE(SPEED),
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
    /** AUD-05: Audio › Extract, only the picked video's sound, at the playhead on an audio track. */
    data object SoundOnly : ImportTarget
}

/** A gesture's or slider's look of [clipId] at the playhead [atUs], shown before it is committed. */
data class LiveVisual(val clipId: String, val look: ClipVisual, val atUs: Long)

/** The timeline the preview draws: with a gesture's look not yet committed, and uncropped while cropping. */
object LiveLook {
    fun apply(m: ProjectManifest, live: LiveVisual?, croppingClipId: String?, style: LiveStyle? = null, text: Pair<String, String>? = null): ProjectManifest {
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
        // The live look goes in exactly as the commit will put it: into the keyframe at the playhead if animated.
        if (live != null) t = (KeyframeEdits.setVisualAt(t, FrameMath(m.settings.frameRate), listOf(live.clipId), live.atUs) { live.look } as? EditResult.Applied)?.timeline ?: t
        if (croppingClipId != null && t.clip(croppingClipId)?.kind?.trackKind == TrackKind.VIDEO) t = VisualEdits.uncropped(t, croppingClipId)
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

    fun open(level: ClipLevel?) = vm.updateView { it.copy(clipLevel = level, transformTab = null) }

    // ---- Transform › Advanced (M3 Part C2) ----------------------------------------------------------

    fun openAdvanced() = vm.updateView { it.copy(clipLevel = ClipLevel.TRANSFORM, transformTab = TransformTab.POSITION) }
    fun showTab(tab: TransformTab) = vm.updateView { it.copy(transformTab = tab) }

    /** The check mark or the back gesture: the panel closes and every change stays. */
    fun closeAdvanced() {
        commitLive()
        vm.updateView { it.copy(transformTab = null) }
    }

    /** True while the Advanced panel is shown for a selected picture or text clip. */
    fun advancedOpen(v: EditorView = view): Boolean =
        v.transformTab != null && v.clipLevel == ClipLevel.TRANSFORM && v.selectedKeyframe == null && !v.curveEditor && selectedVisual() != null

    /** Reset: the current tab's values back to their defaults, as one undo step. */
    fun resetAdvanced(tab: TransformTab) = when (tab) {
        TransformTab.POSITION -> setTransform(x = 0.0, y = 0.0)
        TransformTab.ZOOM -> setTransform(scale = 1.0)
        TransformTab.ROTATE -> setTransform(rotation = 0.0)
    }

    /** A ruler moved: the look at the playhead with [change], shown live until the finger lifts. */
    fun previewLook(clipId: String, change: (ClipVisual) -> ClipVisual) {
        val look = lookOf(clipId) ?: return
        preview(clipId, change(look))
    }

    // ---- Live changes (gestures, sliders) ---------------------------------------------------------

    fun preview(clipId: String, look: ClipVisual) { vm.live.value = LiveVisual(clipId, look.clamped(), view.playheadUs) }

    /**
     * The finger lifted: the live look becomes one undoable edit. On an animated clip it goes into the keyframe
     * at the playhead, which is added if needed (auto-keyframing, KF-06).
     */
    fun commitLive() {
        val live = vm.live.value ?: return
        val fm = vm.session?.frameMath
        val before = timeline?.clip(live.clipId)?.let { c -> if (fm == null) c.visualAt(live.atUs) else KeyframeEdits.lookAt(fm, c, live.atUs) }
        if (before != live.look) vm.edit { t, fm -> KeyframeEdits.setVisualAt(t, fm, listOf(live.clipId), live.atUs) { live.look } }
        vm.live.value = null
    }

    fun cancelLive() { vm.live.value = null }

    /**
     * The look of [clipId] as the editor edits it now: a gesture's, or its look at the playhead, which is the
     * keyframe's own values when the playhead is within half a frame of one (M3 Part C2, [KeyframeEdits.lookAt]).
     */
    fun lookOf(clipId: String): ClipVisual? {
        vm.live.value?.takeIf { it.clipId == clipId }?.let { return it.look }
        val clip = timeline?.clip(clipId) ?: return null
        val fm = vm.session?.frameMath ?: return clip.visualAt(view.playheadUs)
        return KeyframeEdits.lookAt(fm, clip, view.playheadUs)
    }

    // ---- Buttons ------------------------------------------------------------------------------------

    /** A look change of the selection at the playhead: on animated clips it adds or updates the keyframe there (KF-06). */
    private fun change(transform: (ClipVisual) -> ClipVisual) = vm.edit { t, fm -> KeyframeEdits.setVisualAt(t, fm, view.selection, view.playheadUs, transform) }

    /** Layer order (M3 Part B2): one undoable move of the selected picture or text clip. */
    fun layer(move: LayerMove) {
        val clip = selectedVisual() ?: return
        vm.edit { t, _ -> LayerEdits.move(t, clip.id, move) }
    }

    /** Rotate (M3 Part C2): adds 90° to the current, unbounded angle; four taps from 0 give 360, not 0. */
    fun rotate90() = change { it.copy(rotation = ClipVisual.rotatedQuarter(it.rotation)) }

    /** Mirror (M3 Part C2): flips the selected item left-right; again flips it back. Not animated. */
    fun mirror() = flipHorizontal()
    fun resetTransform() = change { it.copy(x = 0.0, y = 0.0, scale = 1.0, scaleX = 1.0, scaleY = 1.0, rotation = 0.0) }
    fun setTransform(x: Double? = null, y: Double? = null, scale: Double? = null, rotation: Double? = null, scaleX: Double? = null, scaleY: Double? = null) =
        change { it.copy(x = x ?: it.x, y = y ?: it.y, scale = scale ?: it.scale, rotation = rotation ?: it.rotation, scaleX = scaleX ?: it.scaleX, scaleY = scaleY ?: it.scaleY) }
    fun flipHorizontal() = change { it.copy(flipH = !it.flipH) }
    fun flipVertical() = change { it.copy(flipV = !it.flipV) }
    fun setFit(fit: FitMode) = change { it.copy(fit = fit) }
    fun setBackground(kind: BackgroundKind, color: Long? = null) = change { it.copy(background = kind, backgroundColor = color ?: it.backgroundColor) }
    fun setBlend(mode: BlendMode) = change { it.copy(blend = mode) }

    /** PRJ-23: the selected colour clip's colour; remembered as the colour of the next new colour clip or project. */
    fun setClipColour(argb: Int) {
        val clip = selectedVisual()?.takeIf { it.isColor } ?: return
        if (vm.edit { t, _ -> com.vedit.core.model.timeline.ColorClips.setColor(t, listOf(clip.id), argb) }) {
            vm.launch { vm.settingsRepository.setDefaultBackground(argb) }
        }
    }

    /** PRJ-23: a 5 s colour clip at the playhead (on the main track when it is free there), in the last colour chosen. */
    fun addColourClip() = vm.launch {
        val argb = vm.settingsRepository.current().defaultBackground
        val at = view.playheadUs
        vm.edit { t, fm -> com.vedit.core.model.timeline.ColorClips.add(t, fm, argb, fm.timeOf(fm.frameOf(at))) }
    }

    /** A crop shape: the largest crop of that shape centred on the current one (Free: the whole picture). */
    fun chooseCropAspect(aspect: CropAspect) {
        vm.updateView { it.copy(cropAspect = aspect) }
        val clip = selectedVisual() ?: return
        val (w, h) = pictureSize(clip) ?: return
        val crop = VisualGeometry.presetCrop(w, h, aspect.w, aspect.h, (lookOf(clip.id) ?: clip.visual).crop)
        vm.edit { t, fm -> KeyframeEdits.setVisualAt(t, fm, listOf(clip.id), view.playheadUs) { it.copy(crop = crop) } }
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
            if (vm.edit { t, fm -> KeyframeEdits.setVisualAt(t, fm, listOf(clip.id), view.playheadUs) { it.copy(crop = found) } }) {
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
            ImportTarget.SoundOnly -> vm.audio.placeSoundOf(items.first())
            ImportTarget.Timeline -> Unit
        }
    }

    /** Upright picture size of [clip]'s media, or null when unknown. */
    fun pictureSize(clip: Clip): Pair<Int, Int>? {
        // A colour clip (PRJ-23) is a canvas-sized picture.
        if (clip.isColor) return manifest?.settings?.resolution?.let { it.width to it.height }
        val m = manifest?.media?.firstOrNull { it.id == clip.mediaId }?.metadata ?: return null
        val w = m.width ?: return null
        val h = m.height ?: return null
        return VisualGeometry.upright(w, h, m.rotationDegrees)
    }
}
