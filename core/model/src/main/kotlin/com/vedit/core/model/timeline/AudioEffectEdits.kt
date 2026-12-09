package com.vedit.core.model.timeline

import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.AudioGain
import kotlin.math.pow

/**
 * Audio effect edits (M4 Part B), each one pure edit and so one undo step. Like the other sound edits they act on
 * the sound of the selection ([AudioEdits.soundClips]): an audio clip itself, or the sound linked to a video.
 */
object AudioEffectEdits {

    /** Changes the effects of every sound clip of [clipIds] with [change]; values are kept inside their ranges. */
    fun setEffects(t: Timeline, clipIds: Collection<String>, change: (AudioEffects) -> AudioEffects): EditResult {
        val sound = AudioEdits.soundClips(t, clipIds)
        if (sound.isEmpty()) return rejected(AudioEdits.NO_SOUND)
        t.lockedReason(t.trackIdsOf(sound.map { it.id }))?.let { return rejected(it) }
        return applied(ClipEdits.mapClips(t, sound.map { it.id }.toSet()) { c -> c.copy(effects = change(c.effects).clamped()) })
    }

    /**
     * Normalize (AUD-10): the clip [clipId] measured [measuredLufs] as heard; its volume (and every volume keyframe)
     * is scaled so it measures [targetLufs]. Shown and undone like any volume change. Volumes stay within 0–1000%;
     * a clip too quiet to reach the target that way is raised to 1000% and the result says so.
     */
    fun normalize(t: Timeline, clipId: String, measuredLufs: Double, targetLufs: Double = NORMALIZE_LUFS): EditResult {
        val clip = t.clip(clipId) ?: return rejected("That clip no longer exists.")
        if (clip.kind != ClipKind.AUDIO) return rejected(AudioEdits.NO_SOUND)
        t.lockedReason(t.trackIdsOf(listOf(clipId)))?.let { return rejected(it) }
        if (!measuredLufs.isFinite()) return rejected("This clip is silent, so there is nothing to normalize.")
        val factor = 10.0.pow((targetLufs - measuredLufs) / 20)
        return applied(ClipEdits.mapClips(t, setOf(clipId)) { scaleVolume(it, factor) })
    }

    /** [c] with its volume and its volume keyframes multiplied by [factor], within 0–1000%. */
    fun scaleVolume(c: Clip, factor: Double): Clip = c.copy(
        volume = AudioGain.clampVolume(c.volume * factor),
        keyframes = c.keyframes.map { k -> k.copy(values = k.values.copy(volume = AudioGain.clampVolume(k.values.volume * factor))) },
    )

    /** The loudness Normalize aims for (owner, M4 Part B): −14 LUFS. */
    const val NORMALIZE_LUFS = -14.0
}
