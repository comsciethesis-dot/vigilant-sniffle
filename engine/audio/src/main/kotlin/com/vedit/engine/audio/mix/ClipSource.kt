package com.vedit.engine.audio.mix

import com.vedit.core.model.MediaItem

/** A clip's sound as 48 kHz stereo float, streamed from where it was opened (AUD-01). */
interface ClipSource : AutoCloseable {
    /** Adds the next [frames] frames into [out] from frame [offset]; [temp] is scratch of at least `frames × 2`. */
    fun mixInto(out: FloatArray, offset: Int, frames: Int, temp: FloatArray)
}

/** Opens [item]'s sound at source time [sourceUs], at [speedPercent] with or without [keepPitch]. */
fun interface ClipSourceOpener {
    fun open(item: MediaItem, sourceUs: Long, speedPercent: Int, keepPitch: Boolean): ClipSource
}
