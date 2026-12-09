package com.vedit.engine.audio.record

/**
 * A microphone for tests: it "captures" a 1 kHz tone, its first sample at system time [captureStartNanos], and
 * reports timestamps as a real input does (sample F captured at captureStart + F / rate), but only from its
 * [stampAfterReads]th read on, like a device that needs a moment before its first timestamp. [silenceAfterFrames]
 * and [failAfterFrames] simulate another app taking the microphone and the input failing.
 */
class FakeMic(
    private val captureStartNanos: Long,
    override val sampleRate: Int = 48_000,
    private val totalFrames: Long = Long.MAX_VALUE,
    private val stampAfterReads: Int = 3,
    private val silenceAfterFrames: Long = Long.MAX_VALUE,
    private val failAfterFrames: Long = Long.MAX_VALUE,
    private val startError: String? = null,
) : MicInput {
    @Volatile var delivered = 0L
        private set
    @Volatile var released = false
        private set
    private var reads = 0

    override fun start() { startError?.let { throw MicException(it) } }

    override fun read(buf: ShortArray): Int {
        Thread.sleep(2)
        if (delivered >= failAfterFrames) return -6
        val n = minOf(buf.size.toLong(), totalFrames - delivered).toInt()
        if (n <= 0) { Thread.sleep(5); return 0 }
        for (i in 0 until n) buf[i] = (Math.sin(2 * Math.PI * 1000 * (delivered + i) / sampleRate) * 16000).toInt().toShort()
        delivered += n
        reads++
        return n
    }

    override fun stamp(): MicStamp? =
        if (reads < stampAfterReads) null else MicStamp(delivered, captureStartNanos + delivered * 1_000_000_000L / sampleRate)

    override val silenced: Boolean get() = delivered >= silenceAfterFrames

    override fun release() { released = true }
}
