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

    /**
     * AI-03 with a multilingual Whisper: the language heard in the longest piece is used for every piece, so a short
     * piece is not written in another language, and sound tags never become captions. The recording is the English
     * sentence, a pause, then its first 1.5 s again (a short piece on its own).
     */
    @Test
    fun whisperCaptionsKeepOneLanguage() = runBlocking {
        val vadFile = asset("silero_vad.onnx")
        val whisperFile = asset("sherpa-onnx-whisper-tiny.tar.bz2")
        val wavFile = asset("0.wav")
        assumeTrue("test models not packaged", vadFile != null && whisperFile != null && wavFile != null)
        val client = AiClient(context)
        val store = client.models
        store.list().forEach { store.remove(it.id) }
        suspend fun run(job: AiJob): AiJobState { client.submit(job); return withTimeout(600_000) { client.await(job.id) } }
        fun src(f: File) = AiSource(Uri.fromFile(f).toString(), f.name, f.length())
        for (f in listOf(vadFile!!, whisperFile!!)) {
            val r = run(AiJob.ImportModel(client.newId(), listOf(src(f)), ModelPrecision.SMALLER, 2))
            assertEquals(r.message, AiJobState.Status.DONE, r.status)
        }
        val models = store.list()
        val vad = models.single { it.task == AiTask.VOICE_ACTIVITY }
        val asr = models.single { it.task == AiTask.SPEECH_TO_TEXT }
        assertEquals("whisper", asr.architecture)

        val speech = WaveReader.readWave(wavFile!!.absolutePath).samples
        val mixed = speech + FloatArray(24_000) + speech.copyOf(24_000) + FloatArray(8_000)
        val wav = File(context.cacheDir, "ai-test/two-pieces.wav").apply { parentFile!!.mkdirs() }
        writeWav16k(wav, mixed)
        val durationUs = mixed.size * 1_000_000L / 16_000
        val input = AiAudioInput(Uri.fromFile(wav).toString(), wav.name, 0, durationUs)

        val heard = File(context.cacheDir, "ai-test/whisper.json").apply { delete() }
        val t0 = System.currentTimeMillis()
        val tr = run(AiJob.Transcribe(client.newId(), input, asr.id, vad.id, 2, heard.path))
        assertEquals(tr.message, AiJobState.Status.DONE, tr.status)
        val transcript = AiWire.json.decodeFromString(Transcript.serializer(), heard.readText())
        Log.i(TAG, "Whisper in ${System.currentTimeMillis() - t0} ms: ${transcript.segments.map { "${it.startUs}-${it.endUs}: ${it.text}" }}")
        val text = transcript.segments.joinToString(" ") { it.text }
        assertTrue("heard \"$text\"", text.uppercase().contains("YELLOW LAMPS"))
        // Everything is written in Latin letters: no piece fell into another language's script, and no sound tags.
        assertTrue("heard \"$text\"", text.none { Character.UnicodeScript.of(it.code).let { s -> s != Character.UnicodeScript.LATIN && s != Character.UnicodeScript.COMMON } })
        assertTrue("heard \"$text\"", text.none { it in "[]()*♪" })

        // The language chosen in the caption tool is used as given.
        val chosen = File(context.cacheDir, "ai-test/whisper-en.json").apply { delete() }
        val en = run(AiJob.Transcribe(client.newId(), input, asr.id, vad.id, 2, chosen.path, language = "en"))
        assertEquals(en.message, AiJobState.Status.DONE, en.status)
        val enText = AiWire.json.decodeFromString(Transcript.serializer(), chosen.readText()).segments.joinToString(" ") { it.text }
        Log.i(TAG, "Whisper, English chosen: $enText")
        assertTrue("heard \"$enText\"", enText.uppercase().contains("YELLOW LAMPS"))

        store.list().forEach { store.remove(it.id) }
    }

    private fun writeWav16k(out: File, samples: FloatArray) {
        val data = java.nio.ByteBuffer.allocate(44 + samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + samples.size * 2).put("WAVE".toByteArray())
        data.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(16_000).putInt(32_000).putShort(2).putShort(16)
        data.put("data".toByteArray()).putInt(samples.size * 2)
        for (v in samples) data.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        out.writeBytes(data.array())
    }

    private companion object {
        const val TAG = "SpeechJobsTest"
    }
}
