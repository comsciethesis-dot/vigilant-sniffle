package com.vedit.ai.runtime

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vedit.core.model.ai.AiAudioInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.BeatsFound
import com.vedit.core.model.ai.SoundLineUp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** AUD-15 beats and AUD-16 line up through the AI engine's process, on WAV files the test writes. No model needed. */
@RunWith(AndroidJUnit4::class)
class SoundJobsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "test-sound").apply { deleteRecursively(); mkdirs() }

    @After fun tearDown() { dir.deleteRecursively() }

    /** 44.1 kHz stereo 16-bit WAV of quiet noise with a drum-like hit at each of [hitsUs]. */
    private fun wav(file: File, seconds: Double, hitsUs: List<Long>, gain: Double, seed: Int) {
        val rate = 44_100
        val n = (seconds * rate).toInt()
        val rnd = Random(seed)
        val mono = FloatArray(n) { (rnd.nextDouble(-1.0, 1.0) * 0.004).toFloat() }
        for (h in hitsUs) {
            val start = (h * rate / 1_000_000L).toInt()
            for (i in 0 until rate / 5) {
                val at = start + i
                if (at !in 0 until n) continue
                val env = exp(-i / (rate * 0.03))
                mono[at] += (gain * env * (0.6 * rnd.nextDouble(-1.0, 1.0) + 0.4 * sin(2 * PI * 150 * i / rate))).toFloat()
            }
        }
        val data = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in mono) { val s = (v.coerceIn(-1f, 1f) * 32767).toInt().toShort(); data.putShort(s); data.putShort(s) }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + n * 4); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(2); putInt(rate); putInt(rate * 4); putShort(4); putShort(16)
            put("data".toByteArray()); putInt(n * 4)
        }
        RandomAccessFile(file, "rw").use { it.setLength(0); it.write(header.array()); it.write(data.array()) }
    }

    private fun input(f: File, fromUs: Long, untilUs: Long) = AiAudioInput(Uri.fromFile(f).toString(), f.name, fromUs, untilUs)

    @Test fun beatsAndLineUpThroughTheEngine() = runBlocking {
        val client = AiClient(context)
        suspend fun run(job: AiJob): AiJobState { client.submit(job); return withTimeout(120_000) { client.await(job.id) } }

        // Beats: 124 a minute from 1 s; analysed from source 2 s, so times come back in the file's own time.
        val step = 60_000_000.0 / 124
        val beats = generateSequence(0) { it + 1 }.map { 1_000_000L + (it * step).toLong() }.takeWhile { it < 19_000_000L }.toList()
        val song = File(dir, "song.wav").also { wav(it, 20.0, beats, 0.8, 1) }
        val beatsOut = File(dir, "beats.json")
        val b = run(AiJob.FindBeats(client.newId(), input(song, 2_000_000L, 20_000_000L), beatsOut.path))
        assertEquals(b.message, AiJobState.Status.DONE, b.status)
        val found = AiWire.json.decodeFromString(BeatsFound.serializer(), beatsOut.readText())
        Log.i(TAG, "Beats: ${found.bpm} bpm, ${found.beatsUs.size} beats, first ${found.beatsUs.take(4)}; ${b.message}")
        assertEquals(124.0, found.bpm!!, 1.5)
        val expected = beats.filter { it >= 2_100_000L }
        val missed = expected.filter { e -> found.beatsUs.none { abs(it - e) <= 25_000 } }
        assertTrue("missed $missed", missed.size <= 1)

        // Line up: the second recorder started 4.35 s later and hears the same hits more quietly.
        val rnd = Random(7)
        val events = ArrayList<Long>().apply { var t = 300_000L; while (t < 30_000_000L) { add(t); t += rnd.nextLong(150_000L, 800_000L) } }
        val cam = File(dir, "camera.wav").also { wav(it, 30.0, events, 0.8, 2) }
        val lag = 4_350_000L
        val mic = File(dir, "mic.wav").also { wav(it, 22.0, events.map { e -> e - lag }, 0.3, 3) }
        val alignOut = File(dir, "align.json")
        val a = run(AiJob.AlignSound(client.newId(), input(cam, 0, 30_000_000L), input(mic, 1_000_000L, 22_000_000L), alignOut.path))
        assertEquals(a.message, AiJobState.Status.DONE, a.status)
        val lineUp = AiWire.json.decodeFromString(SoundLineUp.serializer(), alignOut.readText())
        Log.i(TAG, "Line up: $lineUp; ${a.message}")
        assertNotNull(lineUp.lagUs)
        // mic at 1 s + y is camera at 0 + y + lagUs, so lagUs = 1 s + 4.35 s.
        assertEquals((1_000_000L + lag).toDouble(), lineUp.lagUs!!.toDouble(), 15_000.0)

        // Two unrelated recordings: no match.
        val other = File(dir, "other.wav").also { wav(it, 20.0, (0 until 30).map { 200_000L + it * 610_000L + (it * it * 7919L % 300_000L) }, 0.8, 4) }
        val noneOut = File(dir, "none.json")
        val n = run(AiJob.AlignSound(client.newId(), input(cam, 0, 30_000_000L), input(other, 0, 20_000_000L), noneOut.path))
        assertEquals(n.message, AiJobState.Status.DONE, n.status)
        val none = AiWire.json.decodeFromString(SoundLineUp.serializer(), noneOut.readText())
        Log.i(TAG, "Unrelated: $none; ${n.message}")
        assertNull(none.lagUs)
    }

    private companion object {
        const val TAG = "SoundJobsTest"
    }
}
