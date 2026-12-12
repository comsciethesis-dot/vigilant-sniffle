package com.vedit.engine.audio.mix

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.SpeedCurve

/** A clip's sound as 48 kHz stereo float, streamed from where it was opened (AUD-01). */
interface ClipSource : AutoCloseable {
    /** Adds the next [frames] frames into [out] from frame [offset]; [temp] is scratch of at least `frames × 2`. */
    fun mixInto(out: FloatArray, offset: Int, frames: Int, temp: FloatArray)
}

/** How fast a clip's sound is read from the point it is opened: a constant speed (VID-09) or a ramp (VID-14). */
sealed interface SoundSpeed {
    data class Constant(val percent: Int) : SoundSpeed

    /** [curve], with the sound opened [offsetUs] into the clip. */
    data class Ramp(val curve: SpeedCurve, val offsetUs: Long) : SoundSpeed

    companion object {
        /** [clip]'s speed for sound opened [offsetUs] into it. */
        fun of(clip: Clip, offsetUs: Long): SoundSpeed = clip.speedCurve?.let { Ramp(it, offsetUs) } ?: Constant(clip.speedPercent)
    }
}

/** Opens [item]'s sound at source time [sourceUs], at [speed] with or without [keepPitch]. */
fun interface ClipSourceOpener {
    fun open(item: MediaItem, sourceUs: Long, speed: SoundSpeed, keepPitch: Boolean): ClipSource
}
