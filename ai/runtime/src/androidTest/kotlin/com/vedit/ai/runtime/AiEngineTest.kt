package com.vedit.ai.runtime

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.k2fsa.sherpa.onnx.WaveReader
import com.vedit.ai.speech.LoadedModel
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiSource
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.project.ai.ModelImport
import com.vedit.core.project.ai.ModelStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * AI-01, AI-02 on a real device: real sherpa-onnx models (Silero VAD, GTCRN, Moonshine tiny) imported, loaded and run,
 * and the AI engine's own process driven through [AiClient]. The models come from CI (build/test-models as assets);
 * without them these tests are skipped.
 */
@RunWith(AndroidJUnit4::class)
class AiEngineTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Copies test asset [name] to a file, or null when the asset isn't packaged. */
    private fun asset(name: String): File? = try {
        val out = File(context.cacheDir, "test-models/$name").apply { parentFile!!.mkdirs() }
        if (!out.isFile) context.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        out
    } catch (e: java.io.IOException) {
        null
    }

    private fun source(f: File, name: String = f.name) = ModelImport.Source(name, f.length()) { f.inputStream() }

    @Test
    fun realSpeechModelsImportLoadAndRun() {
        val vadFile = asset("silero_vad.onnx")
        val gtcrnFile = asset("gtcrn_simple.onnx")
        val moonFile = asset("sherpa-onnx-moonshine-tiny-en-int8.tar.bz2")
        val wavFile = asset("0.wav")
        assumeTrue("test models not packaged", vadFile != null && gtcrnFile != null && moonFile != null && wavFile != null)
        val store = ModelStore(File(context.cacheDir, "models-test").apply { deleteRecursively(); mkdirs() })
        val host = ModelHost(store, { MemoryNow(12L shl 30, 6L shl 30) })
        val wave = WaveReader.readWave(wavFile!!.absolutePath)
        assertEquals(16_000, wave.sampleRate)

        val t0 = System.currentTimeMillis()
        val moon = ModelImport(store).run(listOf(source(moonFile!!)), ModelPrecision.SMALLER).manifest
        Log.i(TAG, "Moonshine archive imported in ${System.currentTimeMillis() - t0} ms: ${moon.files.map { it.path }}")
        assertEquals(AiTask.SPEECH_TO_TEXT, moon.task)
        val check = host.testLoad(moon, 2)
        Log.i(TAG, "Moonshine: ${check.message}")
        assertTrue(check.message, check.ok)
        val rec = host.get(store.read(moon.id)!!, 2) as LoadedModel.Recognizer
        val stream = rec.recognizer.createStream()
        stream.acceptWaveform(wave.samples, wave.sampleRate)
        rec.recognizer.decode(stream)
        val text = rec.recognizer.getResult(stream).text
        stream.release()
        Log.i(TAG, "Moonshine heard: $text")
        assertTrue("heard \"$text\"", text.uppercase().contains("YELLOW LAMPS"))

        val vad = ModelImport(store).run(listOf(source(vadFile!!)), ModelPrecision.SMALLER).manifest
        val v = host.get(vad, 1) as LoadedModel.VoiceActivity
        // One second of silence, then the recording: speech is found, and it starts after the silence.
        val samples = FloatArray(16_000) + wave.samples
        val window = v.config.sileroVadModelConfig.windowSize
        var i = 0
        val starts = mutableListOf<Long>()
        while (i + window <= samples.size) {
            v.vad.acceptWaveform(samples.copyOfRange(i, i + window))
            while (!v.vad.empty()) { starts += v.vad.front().start; v.vad.pop() }
            i += window
        }
        v.vad.flush()
        while (!v.vad.empty()) { starts += v.vad.front().start; v.vad.pop() }
        Log.i(TAG, "VAD speech starts at samples $starts")
        assertTrue(starts.isNotEmpty())
        assertTrue("first speech at ${starts.first()}", starts.first() >= 12_000)

        val dn = ModelImport(store).run(listOf(source(gtcrnFile!!)), ModelPrecision.SMALLER).manifest
        val d = host.get(dn, 2) as LoadedModel.Denoiser
        val out = d.denoiser.run(wave.samples, wave.sampleRate)
        Log.i(TAG, "GTCRN: ${wave.samples.size} samples in, ${out.samples.size} out at ${out.sampleRate} Hz")
        assertTrue(out.samples.size > wave.samples.size * 0.9 * out.sampleRate / wave.sampleRate)
        assertTrue(host.unloadIfIdle())
    }

    @Test
    fun theEngineProcessImportsChecksAndRemovesModels() = runBlocking {
        val vadFile = asset("silero_vad.onnx")
        assumeTrue("test models not packaged", vadFile != null)
        val client = AiClient(context)
        val store = client.models
        store.list().forEach { store.remove(it.id) }

        suspend fun run(job: AiJob): AiJobState { client.submit(job); return withTimeout(180_000) { client.await(job.id) } }

        val imported = run(AiJob.ImportModel(client.newId(), listOf(AiSource(Uri.fromFile(vadFile).toString(), "silero_vad.onnx", vadFile!!.length())), ModelPrecision.SMALLER, 2))
        Log.i(TAG, "Import through the engine: ${imported.status} ${imported.message}")
        assertEquals(imported.message, AiJobState.Status.DONE, imported.status)
        val m = store.list().single()
        assertNotNull(m.lastCheck)
        assertTrue(m.lastCheck!!.ok)
        assertNotNull(m.ramMeasuredBytes)

        val again = run(AiJob.ImportModel(client.newId(), listOf(AiSource(Uri.fromFile(vadFile).toString(), "silero_vad.onnx", vadFile.length())), ModelPrecision.SMALLER, 2))
        assertEquals(AiJobState.Status.FAILED, again.status)
        assertTrue(again.message!!, again.message!!.contains("already imported"))

        assertEquals(AiJobState.Status.DONE, run(AiJob.Verify(client.newId(), m.id)).status)
        assertEquals(AiJobState.Status.DONE, run(AiJob.Rename(client.newId(), m.id, "Voice")).status)
        assertEquals("Voice", store.read(m.id)!!.name)

        // A file named like a model but holding something else is refused, and whatever happens in the engine the
        // app gets an answer: a failed load, or the engine's process ending.
        val fake = File(context.cacheDir, "fake/silero_vad.onnx").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(4096) { (it * 7).toByte() }) }
        val bad = run(AiJob.ImportModel(client.newId(), listOf(AiSource(Uri.fromFile(fake).toString(), "silero_vad.onnx", fake.length())), ModelPrecision.SMALLER, 2))
        Log.i(TAG, "Fake model: ${bad.status} ${bad.message}")
        assertEquals(AiJobState.Status.FAILED, bad.status)

        assertEquals(AiJobState.Status.DONE, run(AiJob.Remove(client.newId(), m.id)).status)
        store.list().forEach { store.remove(it.id) }
        assertTrue(store.list().isEmpty())
    }

    private companion object {
        const val TAG = "AiEngineTest"
    }
}
