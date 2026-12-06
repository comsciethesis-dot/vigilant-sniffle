package com.vedit.engine.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.MediaType
import com.vedit.engine.media.device.DeviceCapabilitiesProbe
import com.vedit.engine.media.device.DeviceReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Acceptance criteria 9 and 10: real probing of generated fixtures with the device's media stack. */
@RunWith(AndroidJUnit4::class)
class MediaProberTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prober = MediaProber(context.contentResolver)
    private lateinit var dir: File

    @Before fun setUp() {
        dir = File(context.cacheDir, "fixtures").apply { deleteRecursively(); mkdirs() }
    }

    private fun supported(file: File): ProbeResult.Supported {
        val r = prober.probe(Uri.fromFile(file))
        assertTrue("Expected supported, got $r", r is ProbeResult.Supported)
        return r as ProbeResult.Supported
    }

    private fun unsupported(file: File): String {
        val r = prober.probe(Uri.fromFile(file))
        assertTrue("Expected unsupported, got $r", r is ProbeResult.Unsupported)
        return (r as ProbeResult.Unsupported).reason
    }

    @Test fun mp4H264() {
        val f = File(dir, "clip.mp4").also { Fixtures.h264Mp4(it) }
        val r = supported(f)
        assertEquals(MediaType.VIDEO, r.type)
        assertEquals("clip.mp4", r.displayName)
        assertEquals("MP4", r.metadata.container)
        assertTrue(r.metadata.videoCodec!!, r.metadata.videoCodec!!.startsWith("H.264"))
        assertEquals(Fixtures.MP4_WIDTH, r.metadata.width)
        assertEquals(Fixtures.MP4_HEIGHT, r.metadata.height)
        val expected = Fixtures.MP4_FRAMES * 1_000_000L / Fixtures.MP4_FPS
        val frame = 1_000_000L / Fixtures.MP4_FPS
        assertTrue("duration ${r.metadata.durationUs}", abs(r.metadata.durationUs!! - expected) <= frame)
        assertEquals(f.length(), r.metadata.sizeBytes)
        assertFalse(r.metadata.isHdr)
    }

    @Test fun mp3() {
        val f = File(dir, "tone.mp3").also { Fixtures.silentMp3(it) }
        val r = supported(f)
        assertEquals(MediaType.AUDIO, r.type)
        assertEquals("MP3", r.metadata.container)
        assertEquals("MP3", r.metadata.audioCodec)
        assertEquals(Fixtures.MP3_SAMPLE_RATE, r.metadata.audioSampleRate)
        assertEquals(1, r.metadata.audioChannels)
        val expected = Fixtures.MP3_FRAMES * 1152L * 1_000_000 / Fixtures.MP3_SAMPLE_RATE
        assertTrue("duration ${r.metadata.durationUs} vs $expected", abs(r.metadata.durationUs!! - expected) <= 30_000)
    }

    @Test fun wav() {
        val f = File(dir, "tone.wav").also { Fixtures.wav(it, 48_000, 2, 1_500) }
        val r = supported(f)
        assertEquals(MediaType.AUDIO, r.type)
        assertEquals("WAV", r.metadata.container)
        assertEquals("PCM", r.metadata.audioCodec)
        assertEquals(48_000, r.metadata.audioSampleRate)
        assertEquals(2, r.metadata.audioChannels)
        assertTrue("duration ${r.metadata.durationUs}", abs(r.metadata.durationUs!! - 1_500_000) <= 1_000)
    }

    @Test fun jpegAndPng() {
        val jpg = File(dir, "photo.jpg").also { Fixtures.image(it, 640, 480, Bitmap.CompressFormat.JPEG) }
        val png = File(dir, "art.png").also { Fixtures.image(it, 200, 100, Bitmap.CompressFormat.PNG) }
        supported(jpg).let {
            assertEquals(MediaType.IMAGE, it.type)
            assertEquals("JPEG", it.metadata.container)
            assertEquals(640, it.metadata.width)
            assertEquals(480, it.metadata.height)
            assertEquals(null, it.metadata.durationUs)
        }
        supported(png).let {
            assertEquals(MediaType.IMAGE, it.type)
            assertEquals("PNG", it.metadata.container)
            assertEquals(200, it.metadata.width)
            assertEquals(100, it.metadata.height)
        }
    }

    @Test fun unsupportedFilesGiveSpecificReasons() {
        val gif = File(dir, "anim.gif").apply { writeBytes("GIF89a".toByteArray() + ByteArray(100)) }
        assertTrue(unsupported(gif).startsWith("GIF files are not supported"))
        val text = File(dir, "notes.mp4").apply { writeText("these are just some notes, not a video") }
        assertTrue(unsupported(text).startsWith("Unrecognised file format"))
        val empty = File(dir, "empty.mp3").apply { writeBytes(ByteArray(0)) }
        assertEquals("The file is empty.", unsupported(empty))
        val broken = File(dir, "broken.mp4").apply {
            writeBytes(byteArrayOf(0, 0, 0, 0x18) + "ftypisom".toByteArray() + ByteArray(12) + ByteArray(500) { 7 })
        }
        val reason = unsupported(broken)
        assertTrue(reason, reason.contains("MP4"))
    }

    @Test fun sameFileTwiceIsDuplicateAndOtherFileIsNot() {
        val a = File(dir, "a.wav").also { Fixtures.wav(it, durationMs = 1_000) }
        val copy = File(dir, "copy-of-a.wav").also { a.copyTo(it) }
        val b = File(dir, "b.wav").also { Fixtures.wav(it, durationMs = 1_200) }
        val fa = supported(a).fingerprint
        assertTrue(fa.matches(supported(a).fingerprint))
        assertTrue(fa.matches(supported(copy).fingerprint))
        assertFalse(fa.matches(supported(b).fingerprint))
    }

    @Test fun thumbnailsForVideoAndImages() {
        val gen = ThumbnailGenerator(context.contentResolver)
        val mp4 = File(dir, "t.mp4").also { Fixtures.h264Mp4(it) }
        val jpg = File(dir, "t.jpg").also { Fixtures.image(it, 1600, 1200, Bitmap.CompressFormat.JPEG) }
        for ((src, type) in listOf(mp4 to MediaType.VIDEO, jpg to MediaType.IMAGE)) {
            val out = File(dir, "${src.name}.thumb.jpg")
            assertTrue(gen.generate(Uri.fromFile(src), type, 1_000_000, out))
            val bmp = BitmapFactory.decodeFile(out.absolutePath)
            assertNotNull(bmp)
            assertTrue(maxOf(bmp.width, bmp.height) <= ThumbnailGenerator.MAX_SIZE)
        }
        val wav = File(dir, "t.wav").also { Fixtures.wav(it) }
        assertFalse(gen.generate(Uri.fromFile(wav), MediaType.AUDIO, 1_500_000, File(dir, "none.jpg")))
    }

    @Test fun deviceCapabilitiesComeFromRealApis() {
        val caps = DeviceCapabilitiesProbe(context).probe()
        assertTrue(caps.memory.totalBytes > 0)
        assertTrue(caps.cpuCores > 0)
        assertTrue("AVC decoder expected", caps.videoCodecs.any { it.mime == "video/avc" && !it.isEncoder })
        assertTrue("GL renderer or error expected", caps.gl.renderer != null || caps.gl.error != null)
        val report = DeviceReport.format(caps, "test")
        assertTrue(report.contains("Physical RAM (totalMem)"))
        assertTrue(report.contains("H.264"))
        println(report)
    }
}
