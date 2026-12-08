package com.vedit.feature.editor

import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.KeyframeEdits
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The editor's keyframe commands (KF-01..KF-08), CapCut-style: the diamond in the control row, diamonds on
 * the timeline, easing, the curve editor, and copy and paste. Each change is one pure edit in `:core:model`
 * through [EditorViewModel.edit], so one undo step.
 */
class KeyframeActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline get() = vm.session?.manifest?.value?.timeline

    /** Keyframes copied with Copy keyframes (KF-08), offsets from their clip's start; empty when nothing is copied. */
    val clipboard = MutableStateFlow<List<Keyframe>>(emptyList())

    /** The one selected clip that can be animated (video, photo or text), or null. */
    fun animatableClip(): Clip? {
        val t = timeline ?: return null
        return view.selection.singleOrNull()?.let { t.clip(it) }?.takeIf { KeyframeEdits.animatable(it) }
    }

    /** True when the playhead is on a keyframe of [clip]: the diamond button is filled and removes it. */
    fun onKeyframe(clip: Clip): Boolean {
        val fm = vm.session?.frameMath ?: return false
        return KeyframeEdits.keyframeAt(fm, clip, view.playheadUs) != null
    }

    /** The diamond button: adds a keyframe at the playhead, or removes the one there. */
    fun toggleAtPlayhead() {
        val clip = animatableClip() ?: return vm.showMessage("Select a video, photo or text clip to animate.")
        val had = onKeyframe(clip)
        if (vm.edit { t, fm -> KeyframeEdits.toggle(t, fm, clip.id, view.playheadUs) } && !had && clip.keyframes.isEmpty()) {
            vm.showInfo("Keyframe added. Move the playhead and change the clip: a keyframe is added there automatically.")
        }
    }

    /** A diamond tapped on the timeline: the playhead jumps to it and the toolbar shows its tools. */
    fun select(clipId: String, offsetUs: Long) {
        val clip = timeline?.clip(clipId) ?: return
        vm.updateView {
            it.copy(selection = setOf(clipId), selectedMarkerId = null, clipLevel = null, selectedKeyframe = KeyframeRef(clipId, offsetUs), curveEditor = false)
        }
        vm.setPlayhead(clip.startUs + offsetUs)
        vm.settlePlayhead()
    }

    /** Back to the clip's tools. */
    fun deselect() = vm.updateView { it.copy(selectedKeyframe = null, curveEditor = false) }

    /** The selected keyframe, or null. */
    fun selected(): Keyframe? {
        val ref = view.selectedKeyframe ?: return null
        return timeline?.clip(ref.clipId)?.keyframes?.firstOrNull { it.offsetUs == ref.offsetUs }
    }

    /** A diamond dragged to timeline time [toUs]: the keyframe moves (snapping to a frame) and stays selected. */
    fun move(clipId: String, offsetUs: Long, toUs: Long) {
        val ok = vm.edit { t, fm -> KeyframeEdits.move(t, fm, clipId, offsetUs, toUs) }
        if (!ok) return
        val clip = timeline?.clip(clipId) ?: return
        val fm = vm.session?.frameMath ?: return
        val k = (fm.nearestFrame(toUs) - fm.frameOf(clip.startUs)).coerceIn(0, fm.framesBetween(clip.startUs, clip.endUs) - 1)
        val offset = KeyframeEdits.offsetOf(fm, clip, k)
        vm.updateView { it.copy(selection = setOf(clipId), selectedKeyframe = KeyframeRef(clipId, offset)) }
        vm.setPlayhead(clip.startUs + offset)
        vm.settlePlayhead()
    }

    fun setEasing(easing: Easing, curve: BezierCurve? = null) {
        val ref = view.selectedKeyframe ?: return
        vm.edit { t, _ -> KeyframeEdits.setEasing(t, ref.clipId, ref.offsetUs, easing, curve) }
    }

    fun openCurve() {
        val kf = selected() ?: return
        // The editor starts from the keyframe's own curve, so opening it doesn't change the motion.
        if (kf.easing != Easing.CUSTOM) setEasing(Easing.CUSTOM, kf.timing)
        vm.updateView { it.copy(curveEditor = true) }
    }

    fun closeCurve() = vm.updateView { it.copy(curveEditor = false) }

    fun deleteSelected() {
        val ref = view.selectedKeyframe ?: return
        if (vm.edit { t, _ -> KeyframeEdits.removeAtOffset(t, ref.clipId, ref.offsetUs) }) deselect()
    }

    /** Copy keyframes (KF-08): the selected clip's whole animation. */
    fun copy() {
        val clip = animatableClip() ?: return
        if (clip.keyframes.isEmpty()) return vm.showMessage("This clip has no keyframes to copy.")
        clipboard.value = clip.keyframes
        vm.showInfo("Copied ${clip.keyframes.size} keyframes. Select another clip and tap Paste keyframes.")
    }

    /** Paste keyframes (KF-08): replaces the selected clip's animation with the copied one, at the same offsets. */
    fun paste() {
        val clip = animatableClip() ?: return
        if (vm.edit { t, fm -> KeyframeEdits.paste(t, fm, clip.id, clipboard.value) }) {
            val pasted = timeline?.clip(clip.id)?.keyframes?.size ?: 0
            vm.showInfo("Pasted $pasted keyframes.")
        }
    }

    /** The result of an edit that might be refused, for previews of drags. */
    internal fun movePreview(clipId: String, offsetUs: Long, toUs: Long): EditResult {
        val t = timeline ?: return EditResult.Rejected("No project is open.")
        val fm = vm.session?.frameMath ?: return EditResult.Rejected("No project is open.")
        return KeyframeEdits.move(t, fm, clipId, offsetUs, toUs)
    }
}
