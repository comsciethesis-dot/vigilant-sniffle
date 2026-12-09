package com.vedit.engine.audio.record

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * A lossless 16-bit PCM WAV file written as it is recorded (AUD-07). The header's sizes are brought up to date and
 * the file synced to storage about once a second, so a crash, a force-stop or a full disk loses at most that last
 * second; [repair] fixes the header of a file left behind. Integer sizes only: a WAV holds at most 4 GiB of data.
 */
class WavWriter(private val file: File, val sampleRate: Int = 48_000, val channels: Int = 1) : Closeable {
    private val raf = RandomAccessFile(file, "rw")
    private val bytesPerFrame = 2 * channels
    private var dataBytes = 0L
    private var syncedBytes = 0L
    private var buffer = ByteArray(0)
    private var closed = false

    init {
        raf.setLength(0)
        raf.write(header(0, sampleRate, channels))
    }

    /** Samples written so far, per channel. */
    val frames: Long get() = dataBytes / bytesPerFrame

    /** True when one more second would pass the WAV size limit. */
    val nearlyFull: Boolean get() = dataBytes + sampleRate.toLong() * bytesPerFrame > MAX_DATA_BYTES

    /** Appends [count] interleaved samples. Throws [IOException] (for example when the disk is full). */
    fun write(samples: ShortArray, count: Int) {
        if (count <= 0) return
        val n = count * 2
        if (buffer.size < n) buffer = ByteArray(n)
        for (i in 0 until count) {
            val s = samples[i].toInt()
            buffer[2 * i] = s.toByte()
            buffer[2 * i + 1] = (s shr 8).toByte()
        }
        try {
            raf.write(buffer, 0, n)
        } catch (e: IOException) {
            // Keep what was written in whole frames: cut a partial write away and finish the header.
            runCatching { raf.setLength(HEADER_BYTES + dataBytes); writeSizes() }
            throw e
        }
        dataBytes += n
        if (dataBytes - syncedBytes >= sampleRate.toLong() * bytesPerFrame) sync()
    }

    /** Brings the header's sizes up to date and flushes the file to storage. */
    fun sync() {
        writeSizes()
        raf.fd.sync()
        syncedBytes = dataBytes
    }

    override fun close() {
        if (closed) return
        closed = true
        try { sync() } finally { raf.close() }
    }

    private fun writeSizes() {
        val end = raf.filePointer
        raf.seek(4); raf.write(le32(36 + dataBytes))
        raf.seek(40); raf.write(le32(dataBytes))
        raf.seek(end)
    }

    companion object {
        const val HEADER_BYTES = 44L
        const val MAX_DATA_BYTES = 0xFFFF_FFFFL - 36

        fun header(dataBytes: Long, sampleRate: Int, channels: Int): ByteArray {
            val blockAlign = 2 * channels
            return "RIFF".toByteArray() + le32(36 + dataBytes) + "WAVE".toByteArray() +
                "fmt ".toByteArray() + le32(16) + le16(1) + le16(channels) + le32(sampleRate.toLong()) +
                le32(sampleRate.toLong() * blockAlign) + le16(blockAlign) + le16(16) +
                "data".toByteArray() + le32(dataBytes)
        }

        /**
         * Fixes the header of a WAV this writer left behind (after a crash or force-stop): the sizes are set from the
         * file's length, in whole frames. Returns the frames it holds, or -1 if it isn't one of ours.
         */
        fun repair(file: File, channels: Int = 1): Long {
            if (!file.isFile || file.length() < HEADER_BYTES) return -1
            RandomAccessFile(file, "rw").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                if (String(magic) != "RIFF") return -1
                val data = ((file.length() - HEADER_BYTES) / (2 * channels)) * (2 * channels)
                raf.setLength(HEADER_BYTES + data)
                raf.seek(4); raf.write(le32(36 + data))
                raf.seek(40); raf.write(le32(data))
                raf.fd.sync()
                return data / (2 * channels)
            }
        }

        private fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        private fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
    }
}
