package com.vedit.feature.editor

import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.keyframe.KeyChannel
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

    /**
     * The one selected clip that can be animated (video, photo, text, audio or effect), or null. With the Volume panel
     * open the diamond keys the volume (KF-04), so for a video it is the video's sound clip.
     */
    fun animatableClip(): Clip? {
        val t = timeline ?: return null
        if (vm.audio.panelShown(view) == SoundPanel.VOLUME) return vm.audio.soundClips().singleOrNull()
        return view.selection.singleOrNull()?.let { t.clip(it) }?.takeIf { KeyframeEdits.animatable(it) }
    }

    /** True when the playhead is within half a frame of a keyframe of [clip] (M3 Part C2): the diamond is filled and removes it. */
    fun onKeyframe(clip: Clip): Boolean {
        val fm = vm.session?.frameMath ?: return false
        return KeyframeEdits.keyframeNear(fm, clip, view.playheadUs) != null
    }

    /** The diamond button: adds a keyframe at the playhead, or removes the one there. */
    fun toggleAtPlayhead() {
        val clip = animatableClip() ?: return vm.showMessage("Select a video, photo, text, audio or effect clip to animate.")
        val had = onKeyframe(clip)
        if (vm.edit { t, fm -> KeyframeEdits.toggle(t, fm, clip.id, view.playheadUs) } && !had && clip.keyframes.isEmpty()) {
            vm.showInfo(
                if (clip.kind == com.vedit.core.model.timeline.ClipKind.AUDIO) "Volume keyframe added. Move the playhead and change the volume: a keyframe is added there automatically."
                else "Keyframe added. Move the playhead and change the clip: a keyframe is added there automatically.",
            )
        }
    }

    /** A diamond tapped on the timeline: the playhead jumps to it and the toolbar shows its tools. */
    fun select(clipId: String, offsetUs: Long) {
        val clip = timeline?.clip(clipId) ?: return
        vm.updateView {
            it.copy(selection = setOf(clipId), selectedMarkerId = null, clipLevel = null, selectedKeyframe = KeyframeRef(clipId, offsetUs), keyframeChannel = null, curveEditor = false)
        }
        vm.setPlayhead(clip.startUs + offsetUs)
        vm.settlePlayhead()
    }

    /** Back to the clip's tools. */
    fun deselect() = vm.updateView { it.copy(selectedKeyframe = null, keyframeChannel = null, curveEditor = false) }

    /** The property the selected keyframe's tools work on (KF-11), or null for all of them. */
    val channel: KeyChannel? get() = view.keyframeChannel

    /** Picks the property the keyframe tools work on (KF-11); null for every property. */
    fun pickChannel(c: KeyChannel?) = vm.updateView { it.copy(keyframeChannel = c) }

    /** The properties the selected keyframe keys on its clip (KF-11). */
    fun selectedChannels(): List<KeyChannel> {
        val ref = view.selectedKeyframe ?: return emptyList()
        val clip = timeline?.clip(ref.clipId) ?: return emptyList()
        val kf = clip.keyframes.firstOrNull { it.offsetUs == ref.offsetUs } ?: return emptyList()
        return KeyframeEdits.keyedChannels(clip, kf)
    }

    /** The easing the tools show for the selected keyframe: the picked property's own, or the keyframe's. */
    fun shownEasing(kf: Keyframe): Easing = channel?.let { kf.easingFor(it).easing } ?: kf.easing

    /** The curve the curve editor shapes: the picked property's, or the keyframe's. */
    fun shownTiming(kf: Keyframe): BezierCurve = channel?.let { kf.timingFor(it) } ?: kf.timing

    /** True when [clip] has a keyframe for [c] within half a frame of the playhead: that property's own diamond is filled. */
    fun channelKeyed(clip: Clip, c: KeyChannel): Boolean {
        val fm = vm.session?.frameMath ?: return false
        return KeyframeEdits.channelKeyNear(fm, clip, view.playheadUs, c) != null
    }

    /** A property's own diamond (KF-11): keys [c] alone at the playhead, or takes it out of the keyframe there. */
    fun toggleChannel(clipId: String, c: KeyChannel) {
        val had = timeline?.clip(clipId)?.let { KeyframeEdits.animated(it, c) } ?: return
        if (vm.edit { t, fm -> KeyframeEdits.toggleChannel(t, fm, clipId, view.playheadUs, c) } && !had) {
            vm.showInfo("${c.label} keyframe added. Move the playhead and change the ${c.label.lowercase()}: it is keyed there automatically.")
        }
    }

    /** The selected keyframe, or null. */
    fun selected(): Keyframe? {
        val ref = view.selectedKeyframe ?: return null
        return timeline?.clip(ref.clipId)?.keyframes?.firstOrNull { it.offsetUs == ref.offsetUs }
    }

    /** The keyframe after the selected one on its clip, where the selected keyframe's curve ends (KF-10), or null. */
    fun nextAfterSelected(): Keyframe? {
        val ref = view.selectedKeyframe ?: return null
        val c = channel
        return timeline?.clip(ref.clipId)?.keyframes?.firstOrNull { it.offsetUs > ref.offsetUs && (c == null || it.keys(c)) }
    }

    /** A diamond dragged to timeline time [toUs]: the keyframe moves (snapping to a frame) and stays selected. */
    fun move(clipId: String, offsetUs: Long, toUs: Long) {
        val ok = vm.edit { t, fm -> KeyframeEdits.move(t, fm, clipId, offsetUs, toUs) }
        if (!ok) return
        val clip = timeline?.clip(clipId) ?: return
        val fm = vm.session?.frameMath ?: return
        val offset = KeyframeEdits.targetOffset(fm, clip, toUs)
        vm.updateView { it.copy(selection = setOf(clipId), selectedKeyframe = KeyframeRef(clipId, offset)) }
        vm.setPlayhead(clip.startUs + offset)
        vm.settlePlayhead()
    }

    fun setEasing(easing: Easing, curve: BezierCurve? = null) {
        val ref = view.selectedKeyframe ?: return
        vm.edit { t, _ -> KeyframeEdits.setEasing(t, ref.clipId, ref.offsetUs, easing, curve, channel) }
    }

    fun openCurve() {
        val kf = selected() ?: return
        // The editor starts from the keyframe's own curve, so opening it doesn't change the motion.
        if (shownEasing(kf) != Easing.CUSTOM) setEasing(Easing.CUSTOM, shownTiming(kf))
        vm.updateView { it.copy(curveEditor = true) }
    }

    fun closeCurve() = vm.updateView { it.copy(curveEditor = false) }

    fun deleteSelected() {
        val ref = view.selectedKeyframe ?: return
        val c = channel
        if (c != null && selectedChannels().size > 1) {
            if (vm.edit { t, _ -> KeyframeEdits.removeChannelAtOffset(t, ref.clipId, ref.offsetUs, c) }) pickChannel(null)
            return
        }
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
