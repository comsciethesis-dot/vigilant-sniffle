package com.vedit.engine.media

import com.vedit.core.model.Fingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.random.Random

class FingerprinterTest {
    private fun fp(file: File, duration: Long? = 1000): Fingerprint = RandomAccessFile(file, "r").use { raf ->
        Fingerprinter.fingerprint({ off, buf, len -> raf.seek(off); raf.read(buf, 0, len) }, raf.length(), duration)
    }

    private fun temp(bytes: ByteArray) = File.createTempFile("fprint", ".bin").apply { writeBytes(bytes); deleteOnExit() }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun hashesFirstAndLastMebibyte() {
        val data = Random(1).nextBytes(3 * 1024 * 1024 + 17)
        val f = fp(temp(data))
        val mb = Fingerprint.SAMPLE_BYTES
        assertEquals(sha(data.copyOfRange(0, mb)), f.headSha256)
        assertEquals(sha(data.copyOfRange(data.size - mb, data.size)), f.tailSha256)
        assertEquals(data.size.toLong(), f.sizeBytes)
    }

    @Test fun smallFilesHashWholeContent() {
        val data = "tiny".toByteArray()
        val f = fp(temp(data))
        assertEquals(sha(data), f.headSha256)
        assertEquals(sha(data), f.tailSha256)
    }

    @Test fun sameContentDifferentFileIsDuplicate() {
        val data = Random(2).nextBytes(2_500_000)
        assertTrue(fp(temp(data)).matches(fp(temp(data.copyOf()))))
    }

    @Test fun changeInMiddleIsNotDetectedButEndsAre() {
        // Documented limit of the 1 MB head/tail scheme: only size, duration and the ends are compared.
        val data = Random(3).nextBytes(3_000_000)
        val tail = data.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }
        assertFalse(fp(temp(data)).matches(fp(temp(tail))))
        val other = data.copyOf(data.size + 1)
        assertNotEquals(fp(temp(data)), fp(temp(other)))
    }
}
