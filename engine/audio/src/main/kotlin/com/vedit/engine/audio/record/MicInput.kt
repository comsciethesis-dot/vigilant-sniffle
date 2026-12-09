package com.vedit.engine.audio.record

/** The microphone's report: [frames] samples had been captured at [nanoTime] (System.nanoTime's clock). */
data class MicStamp(val frames: Long, val nanoTime: Long)

/** The microphone could not be used; [message] is shown to the owner. */
class MicException(message: String) : Exception(message)

/**
 * A mono 16-bit microphone (AUD-07). [AndroidMic] on the phone; a fake in tests, so recording, timing and
 * interruptions can be checked without hardware.
 */
interface MicInput {
    val sampleRate: Int

    /** Starts capturing; throws [MicException] with the reason when the microphone can't be used. */
    fun start()

    /** Blocks until samples are available and copies up to [buf].size of them; a negative value is an error code. */
    fun read(buf: ShortArray): Int

    /** The latest capture timestamp, or null when the input hasn't reported one yet. */
    fun stamp(): MicStamp?

    /** True when Android silenced this recording because another app took the microphone. */
    val silenced: Boolean

    /** Stops capturing and frees the microphone. Safe to call more than once. */
    fun release()
}
