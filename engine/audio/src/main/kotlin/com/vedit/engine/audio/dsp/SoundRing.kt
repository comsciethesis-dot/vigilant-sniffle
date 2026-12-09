package com.vedit.engine.audio.dsp

/**
 * A clip's input sound by absolute 48 kHz frame number, kept for the last [CAPACITY] frames, so the pitch shifter
 * can read a little behind and ahead of the frame being made. Frames never written read as silence.
 */
class SoundRing {
    private val data = FloatArray(CAPACITY * 2)

    /** Frames before [from] are gone or were never written; [to] is the first frame not written yet. */
    var from = 0L
        private set
    var to = 0L
        private set

    /** Starts empty at frame [frame]. */
    fun reset(frame: Long) {
        from = frame; to = frame
        data.fill(0f)
    }

    /** Appends [frames] frames of [src] (from frame 0) at [to]. */
    fun append(src: FloatArray, frames: Int) {
        for (k in 0 until frames) {
            val j = ((to + k) and MASK).toInt() * 2
            data[j] = src[k * 2]
            data[j + 1] = src[k * 2 + 1]
        }
        to += frames
        if (to - from > CAPACITY) from = to - CAPACITY
    }

    fun left(frame: Long): Float = if (frame < from || frame >= to) 0f else data[(frame and MASK).toInt() * 2]
    fun right(frame: Long): Float = if (frame < from || frame >= to) 0f else data[(frame and MASK).toInt() * 2 + 1]

    companion object {
        const val CAPACITY = 16_384
        private const val MASK = (CAPACITY - 1).toLong()
    }
}
