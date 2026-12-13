package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI-03: every Whisper size imports (file names as in sherpa-onnx's release archives and its export script: large
 * and turbo keep full-precision weights in "<name>.weights"), the caption languages, and the note on big models.
 */
class BigWhisperTest {
    private fun files(vararg paths: String) = paths.map { ImportedFile(it, 1000L) }

    private fun detect(name: String, precision: ModelPrecision): Detection.Found {
        val d = "sherpa-onnx-whisper-$name/"
        val list = files(
            "$d$name-encoder.onnx", "$d$name-decoder.onnx", "$d$name-encoder.int8.onnx", "$d$name-decoder.int8.onnx",
            "$d$name-tokens.txt", "${d}test_wavs/0.wav",
            *(if (name.startsWith("large") || name == "turbo") arrayOf("$d$name-encoder.weights", "$d$name-decoder.weights") else emptyArray()),
        )
        val r = ModelDetector.detect(list, "sherpa-onnx-whisper-$name.tar.bz2", precision)
        assertTrue("$name: $r", r is Detection.Found)
        return r as Detection.Found
    }

    @Test
    fun everyWhisperSizeIsFound() {
        for (name in listOf("tiny", "base", "small", "medium", "large-v3", "turbo")) {
            val small = detect(name, ModelPrecision.SMALLER)
            assertEquals("whisper", small.architecture)
            assertEquals("sherpa-onnx-whisper-$name/$name-encoder.int8.onnx", small.path(ModelRoles.ENCODER))
            assertEquals("sherpa-onnx-whisper-$name/$name-decoder.int8.onnx", small.path(ModelRoles.DECODER))
            // The int8 files hold their own weights: no .weights file is kept with them.
            assertTrue(small.roles.none { it.second.endsWith(".weights") })
        }
    }

    @Test
    fun fullPrecisionLargeKeepsItsWeightsFiles() {
        val d = detect("large-v3", ModelPrecision.ACCURATE)
        assertEquals("sherpa-onnx-whisper-large-v3/large-v3-encoder.onnx", d.path(ModelRoles.ENCODER))
        val kept = d.roles.map { it.second }
        assertTrue("sherpa-onnx-whisper-large-v3/large-v3-encoder.weights" in kept)
        assertTrue("sherpa-onnx-whisper-large-v3/large-v3-decoder.weights" in kept)
        assertFalse(kept.any { it.endsWith("0.wav") })
    }

    @Test
    fun weightsFilesCountTowardsMemory() {
        val gb = 1024L * 1024 * 1024
        val est = ModelChecks.ramEstimate(listOf(AiModelFile("encoder", "e.onnx", 1_000_000, "a"), AiModelFile("data", "e.weights", 6 * gb, "b")))
        assertTrue(est > 9 * gb)
        // Over half of a 12 GB phone: refused with a reason, not loaded.
        assertNotNull(ModelChecks.whyNotLoadable(est, 12 * gb, 11 * gb))
    }

    private fun whisper(source: String, paths: List<String>) = AiModelManifest(
        id = "w", name = "w", task = AiTask.SPEECH_TO_TEXT, architecture = "whisper", files = paths.map { AiModelFile("encoder", it, 1, "x") },
        sizeBytes = 1, checksum = "c", ramEstimateBytes = 1, importedAtMs = 0, source = source,
    )

    @Test
    fun bigModelsGetANoteAndEnglishOnlyModelsNoLanguages() {
        assertNull(CaptionLanguages.sizeNote(whisper("sherpa-onnx-whisper-small.tar.bz2", listOf("small-encoder.int8.onnx"))))
        assertTrue(CaptionLanguages.sizeNote(whisper("sherpa-onnx-whisper-medium.tar.bz2", listOf("medium-encoder.int8.onnx")))!!.contains("medium"))
        assertTrue(CaptionLanguages.sizeNote(whisper("sherpa-onnx-whisper-large-v3.tar.bz2", listOf("large-v3-encoder.int8.onnx")))!!.contains("large"))
        assertTrue(CaptionLanguages.sizeNote(whisper("sherpa-onnx-whisper-turbo.tar.bz2", listOf("turbo-encoder.int8.onnx"))) != null)

        assertTrue(CaptionLanguages.multilingualWhisper(whisper("sherpa-onnx-whisper-tiny.tar.bz2", listOf("tiny-encoder.int8.onnx"))))
        assertFalse(CaptionLanguages.multilingualWhisper(whisper("sherpa-onnx-whisper-tiny.en.tar.bz2", listOf("tiny.en-encoder.int8.onnx"))))
        assertEquals("tl", CaptionLanguages.byCode("tl").code)
        assertEquals(CaptionLanguages.AUTO, CaptionLanguages.byCode("xx"))
        assertEquals(CaptionLanguages.AUTO, CaptionLanguages.byCode(null))
        assertEquals(CaptionLanguages.ALL.size, CaptionLanguages.ALL.map { it.code }.toSet().size)
    }
}
