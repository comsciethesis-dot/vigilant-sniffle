package com.vedit.engine.media

import com.vedit.core.model.Fingerprint
import java.io.IOException
import java.security.MessageDigest

/**
 * Computes [Fingerprint]s: size, duration, and SHA-256 of the first and last [Fingerprint.SAMPLE_BYTES].
 * Reads only those two ranges, never the whole file.
 */
object Fingerprinter {
    /** Positional reader: fills `buffer[0 until length]` from file [offset]; returns bytes read, or -1 at end. */
    fun interface PositionalReader {
        fun read(offset: Long, buffer: ByteArray, length: Int): Int
    }

    fun fingerprint(reader: PositionalReader, sizeBytes: Long, durationUs: Long?): Fingerprint {
        val sample = Fingerprint.SAMPLE_BYTES.toLong()
        val headLength = minOf(sample, sizeBytes)
        val tailStart = maxOf(0L, sizeBytes - sample)
        return Fingerprint(
            sizeBytes = sizeBytes,
            durationUs = durationUs,
            headSha256 = sha256(reader, 0, headLength),
            tailSha256 = sha256(reader, tailStart, sizeBytes - tailStart),
        )
    }

    private fun sha256(reader: PositionalReader, start: Long, length: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var pos = start
        val end = start + length
        while (pos < end) {
            val want = minOf(buf.size.toLong(), end - pos).toInt()
            val n = reader.read(pos, buf, want)
            if (n <= 0) throw IOException("File ended at byte $pos while fingerprinting (expected ${end})")
            digest.update(buf, 0, n)
            pos += n
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
