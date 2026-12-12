package com.vedit.ai.runtime

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.k2fsa.sherpa.onnx.WaveReader
import com.vedit.core.model.ai.AiAudioInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiSource
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.model.ai.SpeechFound
import com.vedit.core.model.ai.SpeechText
import com.vedit.core.model.ai.Transcript
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/**
 * AI-03, AI-04, AI-10 through the AI engine's process, as the editor runs them: a real recording (a WAV, decoded by
 * the mixer's reader), real models. Skipped when CI didn't package the models.
 */
@RunWith(AndroidJUnit4::class)
class SpeechJobsTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun asset(name: String): File? = try {
        val out = File(context.cacheDir, "test-models/$name").apply { parentFile!!.mkdirs() }
        if (!out.isFile) context.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        out
    } catch (e: java.io.IOException) {
        null
    }

    @Test
    fun captionsPausesAndNoiseReductionRunInTheEngine() = runBlocking {
        val vadFile = asset("silero_vad.onnx")
        val gtcrnFile = asset("gtcrn_simple.onnx")
        val moonFile = asset("sherpa-onnx-moonshine-tiny-en-int8.tar.bz2")
        val wavFile = asset("0.wav")
        assumeTrue("test models not packaged", vadFile != null && gtcrnFile != null && moonFile != null && wavFile != null)
        val client = AiClient(context)
        val store = client.models
        store.list().forEach { store.remove(it.id) }
        suspend fun run(job: AiJob): AiJobState { client.submit(job); return withTimeout(300_000) { client.await(job.id) } }
        fun src(f: File) = AiSource(Uri.fromFile(f).toString(), f.name, f.length())
        for (f in listOf(vadFile!!, gtcrnFile!!, moonFile!!)) {
            val r = run(AiJob.ImportModel(client.newId(), listOf(src(f)), ModelPrecision.SMALLER, 2))
            assertEquals(r.message, AiJobState.Status.DONE, r.status)
        }
        val models = store.list()
        val vad = models.single { it.task == AiTask.VOICE_ACTIVITY }
        val asr = models.single { it.task == AiTask.SPEECH_TO_TEXT }
        val dn = models.single { it.task == AiTask.SPEECH_ENHANCEMENT }
        val durationUs = WaveReader.readWave(wavFile!!.absolutePath).samples.size * 1_000_000L / 16_000
        val input = AiAudioInput(Uri.fromFile(wavFile).toString(), "0.wav", 0, durationUs)

        // AI-04: speech is found inside the recording.
        val found = File(context.cacheDir, "ai-test/found.json").apply { delete() }
        val f = run(AiJob.FindSpeech(client.newId(), input, vad.id, found.path))
        assertEquals(f.message, AiJobState.Status.DONE, f.status)
        val speech = AiWire.json.decodeFromString(SpeechFound.serializer(), found.readText()).speech
        Log.i(TAG, "Speech: $speech")
        assertTrue(speech.isNotEmpty())
        assertTrue(speech.all { it.startUs >= 0 && it.endUs <= durationUs + 100_000 })

        // AI-03: the words are heard, and captions are made from them.
        val heard = File(context.cacheDir, "ai-test/transcript.json").apply { delete() }
        val t0 = System.currentTimeMillis()
        val tr = run(AiJob.Transcribe(client.newId(), input, asr.id, vad.id, 2, heard.path))
        assertEquals(tr.message, AiJobState.Status.DONE, tr.status)
        val transcript = AiWire.json.decodeFromString(Transcript.serializer(), heard.readText())
        val text = transcript.segments.joinToString(" ") { it.text }
        Log.i(TAG, "Transcribed in ${System.currentTimeMillis() - t0} ms: $text")
        assertTrue("heard \"$text\"", text.uppercase().contains("YELLOW LAMPS"))
        val cues = SpeechText.cues(transcript.segments)
        assertTrue(cues.isNotEmpty())
        assertTrue(cues.all { it.text.length <= SpeechText.MAX_CHARS + 20 && it.endUs > it.startUs })

        // AI-10: a cleaned copy as long as the recording.
        val clean = File(context.cacheDir, "ai-test/clean.wav").apply { delete() }
        val d = run(AiJob.Denoise(client.newId(), input, dn.id, 2, clean.path))
        assertEquals(d.message, AiJobState.Status.DONE, d.status)
        val dataBytes = RandomAccessFile(clean, "r").use { it.seek(40); Integer.reverseBytes(it.readInt()).toLong() }
        val cleanUs = dataBytes / 2 * 1_000_000L / 16_000
        Log.i(TAG, "Cleaned: $cleanUs us of $durationUs us")
        assertTrue("cleaned $cleanUs of $durationUs", kotlin.math.abs(cleanUs - durationUs) < 50_000)

        store.list().forEach { store.remove(it.id) }
    }

    private companion object {
        const val TAG = "SpeechJobsTest"
    }
}
