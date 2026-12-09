package com.vedit.engine.audio.record

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.timeline.RecordingEdits
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.math.abs

/** AUD-07: recording into a WAV with a fake microphone, input-delay compensation, and keeping takes that are cut off. */
class VoiceoverRecorderTest {
    private val dir: File = Files.createTempDirectory("voiceover").toFile()
    private val fm = FrameMath(FrameRate(30, 1))

    @After fun cleanUp() { dir.deleteRecursively() }

    private fun waitUntil(ms: Long = 5_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { if (System.currentTimeMillis() > end) fail("timed out"); Thread.sleep(5) }
    }

    /** A playback clock that started playing timeline time [startUs] at system time [t0]. */
    private fun clock(t0: Long, startUs: Long): (Long) -> Long? = { nanos -> startUs + Math.floorDiv(nanos - t0, 1_000L) }

    @Test fun theVoiceLinesUpWithThePictureWithinOneFrame() {
        val t0 = 1_000_000_000_000L
        val playheadUs = 4_000_000L
        // The microphone's first sample was captured 47 ms after playback started (its start-up and input delay):
        // more than a frame (33 ms), so placing the take at the playhead would put the voice early.
        val delayNs = 47_000_000L
        val mic = FakeMic(captureStartNanos = t0 + delayNs, totalFrames = 48_000)
        val r = VoiceoverRecorder(mic, File(dir, "a.wav"), clock(t0, playheadUs))
        r.start()
        waitUntil { mic.delivered >= 48_000 && r.frames >= 48_000 }
        val take = r.stop()
        assertTrue(mic.released)
        assertNull(take.interruption)
        assertEquals(48_000L, take.frames)
        assertEquals("first sample at the playhead + 47 ms", playheadUs + 47_000, take.firstSampleUs)
        val p = checkNotNull(RecordingEdits.place(fm, playheadUs, take.firstSampleUs, take.frames, take.sampleRate))
        assertTrue("starts on a frame", fm.isBoundary(p.startUs))
        // Every sample lands at the timeline time it was captured at: sample k was captured at t0 + 47 ms + k / rate,
        // when the picture showed playheadUs + 47 ms + k / rate.
        for (k in listOf(0L, 12_345L, 47_999L)) {
            val capturedAtUs = playheadUs + 47_000 + k * 1_000_000 / 48_000
            val placedAtUs = p.startUs - p.sourceInUs + k * 1_000_000 / 48_000
            assertTrue("sample $k: ${placedAtUs - capturedAtUs} us off", abs(placedAtUs - capturedAtUs) <= fm.timeOf(1))
            assertEquals("exactly, before rounding to frames", capturedAtUs, placedAtUs)
        }
        // Without the timestamps it would have been placed at the playhead: more than one frame early.
        val naive = checkNotNull(RecordingEdits.place(fm, playheadUs, null, take.frames, take.sampleRate))
        assertTrue(abs((naive.startUs - naive.sourceInUs) - (playheadUs + 47_000)) > fm.timeOf(1))
    }

    @Test fun theWavIsLosslessAndItsHeaderIsComplete() {
        val file = File(dir, "b.wav")
        val mic = FakeMic(0, totalFrames = 4_800)
        val r = VoiceoverRecorder(mic, file, { null })
        r.start()
        waitUntil { r.frames >= 4_800 }
        val take = r.stop()
        assertNull("no clock: placed uncompensated", take.firstSampleUs)
        assertEquals(44L + 4_800 * 2, file.length())
        RandomAccessFile(file, "r").use { raf ->
            val h = ByteArray(44); raf.readFully(h)
            assertEquals("RIFF", String(h, 0, 4)); assertEquals("WAVE", String(h, 8, 4)); assertEquals("data", String(h, 36, 4))
            assertEquals(36 + 9_600, le32(h, 4)); assertEquals(9_600, le32(h, 40))
            assertEquals(1, le16(h, 22)); assertEquals(48_000, le32(h, 24)); assertEquals(16, le16(h, 34))
            // Sample 12 is exactly what the microphone gave.
            raf.seek(44 + 12 * 2L)
            val b = ByteArray(2); raf.readFully(b)
            val s = ((b[1].toInt() shl 8) or (b[0].toInt() and 0xFF)).toShort()
            assertEquals((Math.sin(2 * Math.PI * 1000 * 12 / 48_000) * 16000).toInt().toShort(), s)
        }
    }

    @Test fun anotherAppTakingTheMicrophoneStopsTheTakeAndKeepsIt() {
        var reason: String? = null
        val mic = FakeMic(0, silenceAfterFrames = 24_000)
        val r = VoiceoverRecorder(mic, File(dir, "c.wav"), { 0L }) { reason = it }
        r.start()
        waitUntil { reason != null }
        val take = r.stop()
        assertTrue(reason!!.startsWith("Another app took the microphone"))
        assertEquals(reason, take.interruption)
        assertTrue("kept: ${take.frames}", take.frames >= 23_000)
        assertEquals(44L + take.frames * 2, take.file.length())
    }

    @Test fun aFailingInputStopsTheTakeAndKeepsIt() {
        var reason: String? = null
        val r = VoiceoverRecorder(FakeMic(0, failAfterFrames = 9_600), File(dir, "d.wav"), { 0L }) { reason = it }
        r.start()
        waitUntil { reason != null }
        val take = r.stop()
        assertTrue(reason!!, reason!!.startsWith("The microphone stopped working"))
        assertEquals(9_600L, take.frames)
    }

    @Test fun aMicrophoneThatCannotStartLeavesNoFile() {
        val file = File(dir, "e.wav")
        try {
            VoiceoverRecorder(FakeMic(0, startError = "The microphone is busy: another app is recording."), file, { 0L }).start()
            fail("should refuse")
        } catch (e: MicException) {
            assertEquals("The microphone is busy: another app is recording.", e.message)
        }
        assertTrue(!file.exists())
    }

    @Test fun aTakeCutOffByACrashIsRepaired() {
        val file = File(dir, "f.wav")
        val w = WavWriter(file)
        w.write(ShortArray(48_000) { 1000 }, 48_000) // one second: synced with its header
        w.write(ShortArray(1_001) { 2000 }, 1_001)  // then the process dies: header not updated, last frame half-written
        RandomAccessFile(file, "rw").use { it.setLength(it.length() - 1) }
        assertEquals("the header still says one second", 96_000, RandomAccessFile(file, "r").use { val h = ByteArray(44); it.readFully(h); le32(h, 40) })
        assertEquals(49_000L, WavWriter.repair(file))
        assertEquals(44L + 49_000 * 2, file.length())
        assertEquals(98_000, RandomAccessFile(file, "r").use { val h = ByteArray(44); it.readFully(h); le32(h, 40) })
        assertEquals(-1L, WavWriter.repair(File(dir, "missing.wav")))
    }

    @Test fun firstSampleTimeComesFromTheTimestamp() {
        val s = MicStamp(frames = 4_800, nanoTime = 2_000_000_000L)
        assertEquals(1_900_000_000L, VoiceoverRecorder.captureStartNanos(s, 48_000))
        assertNotNull(s)
    }

    private fun le32(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
}
