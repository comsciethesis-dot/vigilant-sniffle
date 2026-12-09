package com.vedit.engine.audio.record

import com.vedit.core.model.VLog
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** A finished take: [frames] samples at [sampleRate] in [file]; [interruption] says why it stopped early, if it did. */
data class Take(val file: File, val frames: Long, val sampleRate: Int, val firstSampleUs: Long?, val interruption: String?)

/**
 * Records one voiceover take (AUD-07) from [mic] into the WAV [file], on its own thread.
 *
 * Input delay: once the microphone reports a timestamp (sample F was captured at system time T), the time the first
 * sample was captured is T − F / rate, and [timelineAt] turns that into the timeline time being heard then (the
 * preview's master clock). That is [firstSampleUs], which places the take so the voice lines up with the picture.
 *
 * The take stops early, keeping everything recorded, when the microphone fails, another app takes it, the disk is
 * full or the WAV is full; [onInterrupted] is then called once, from the recording thread, with the reason.
 */
class VoiceoverRecorder(
    private val mic: MicInput,
    private val file: File,
    private val timelineAt: (Long) -> Long?,
    private val onInterrupted: (String) -> Unit = {},
) {
    val sampleRate: Int get() = mic.sampleRate
    @Volatile var frames: Long = 0L
        private set
    @Volatile var firstSampleUs: Long? = null
        private set
    @Volatile private var running = false
    @Volatile private var interruption: String? = null
    private var writer: WavWriter? = null
    private var thread: Thread? = null
    private val peaks = PeakBuffer(sampleRate / BUCKETS_PER_SECOND)

    /** Starts the microphone and the recording thread. Throws [MicException] or [IOException] with a readable reason. */
    fun start() {
        file.parentFile?.mkdirs()
        val w = WavWriter(file, mic.sampleRate, 1)
        try {
            mic.start()
        } catch (e: Exception) {
            w.close(); file.delete()
            throw e
        }
        writer = w
        running = true
        thread = Thread({ loop(w) }, "VeditVoiceover").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    /** Peaks of what was recorded so far, 100 per second, 0..255. */
    fun peaks(): ByteArray = peaks.snapshot()

    /** Stops recording (or collects a take that already stopped), closes the file and frees the microphone. */
    fun stop(): Take {
        running = false
        thread?.join(STOP_WAIT_MS)
        mic.release()
        runCatching { writer?.close() }.onFailure { VLog.w(TAG, "Closing the take failed", it) }
        return Take(file, frames, mic.sampleRate, firstSampleUs, interruption)
    }

    private fun loop(w: WavWriter) {
        val buf = ShortArray(maxOf(1, mic.sampleRate / 50)) // 20 ms
        var reason: String? = null
        while (running) {
            val n = mic.read(buf)
            if (!running) break
            if (n < 0) { reason = "The microphone stopped working (error $n). Everything recorded until then is kept."; break }
            if (mic.silenced) { reason = "Another app took the microphone. Everything recorded until then is kept."; break }
            try {
                w.write(buf, n)
            } catch (e: IOException) {
                reason = if (isDiskFull(e)) "The phone's storage is full. Everything recorded until then is kept."
                else "Saving the recording failed (${e.message}). Everything recorded until then is kept."
                break
            }
            peaks.add(buf, n)
            frames = w.frames
            if (firstSampleUs == null) mic.stamp()?.let { s -> timelineAt(captureStartNanos(s, mic.sampleRate))?.let { firstSampleUs = it } }
            if (w.nearlyFull) { reason = "The recording reached the longest a WAV file can hold (about 12 hours)."; break }
        }
        if (reason != null) {
            interruption = reason
            VLog.w(TAG, reason)
            running = false
            onInterrupted(reason)
        }
    }

    private fun isDiskFull(e: IOException): Boolean {
        val m = (e.message.orEmpty() + " " + e.cause?.message.orEmpty())
        return "ENOSPC" in m || "No space" in m
    }

    /** A growing list of peak levels: the loudest sample of each [bucket] samples, as 0..255. */
    private class PeakBuffer(private val bucket: Int) {
        private var data = ByteArray(1024)
        private var size = 0
        private var current = 0
        private var filled = 0

        @Synchronized fun add(samples: ShortArray, count: Int) {
            for (i in 0 until count) {
                val v = abs(samples[i].toInt())
                if (v > current) current = v
                if (++filled == bucket) {
                    if (size == data.size) data = data.copyOf(size * 2)
                    data[size++] = (minOf(current, 32767) * 255 / 32767).toByte()
                    current = 0; filled = 0
                }
            }
        }

        @Synchronized fun snapshot(): ByteArray = data.copyOf(size)
    }

    companion object {
        const val BUCKETS_PER_SECOND = 100
        private const val STOP_WAIT_MS = 2_000L
        private const val TAG = "Voiceover"

        /** System time at which the first sample was captured, from a timestamp of sample [MicStamp.frames]. */
        fun captureStartNanos(s: MicStamp, sampleRate: Int): Long = s.nanoTime - Math.floorDiv(Math.multiplyExact(s.frames, 1_000_000_000L), sampleRate.toLong())
    }
}
