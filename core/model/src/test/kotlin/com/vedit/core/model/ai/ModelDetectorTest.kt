package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-01: the file lists are those of the real sherpa-onnx release archives. */
class ModelDetectorTest {
    private fun files(vararg paths: String) = paths.map { ImportedFile(it, 1000L) }

    private fun found(d: Detection): Detection.Found {
        assertTrue("expected a model, got $d", d is Detection.Found)
        return d as Detection.Found
    }

    @Test
    fun sileroVadAloneIsVoiceActivity() {
        val d = found(ModelDetector.detect(files("silero_vad.onnx"), "silero_vad.onnx", ModelPrecision.SMALLER))
        assertEquals(AiTask.VOICE_ACTIVITY, d.task)
        assertEquals("silero", d.architecture)
        assertEquals("silero_vad.onnx", d.path(ModelRoles.MODEL))
    }

    @Test
    fun gtcrnIsNoiseReduction() {
        val d = found(ModelDetector.detect(files("gtcrn_simple.onnx"), "gtcrn_simple.onnx", ModelPrecision.SMALLER))
        assertEquals(AiTask.SPEECH_ENHANCEMENT, d.task)
        assertEquals("gtcrn", d.architecture)
    }

    @Test
    fun whisperArchiveKeepsTheChosenPrecisionAndDropsTestRecordings() {
        val dir = "sherpa-onnx-whisper-tiny.en/"
        val list = files(
            "${dir}tiny.en-decoder.int8.onnx", "${dir}tiny.en-decoder.onnx", "${dir}tiny.en-encoder.int8.onnx",
            "${dir}tiny.en-encoder.onnx", "${dir}tiny.en-tokens.txt", "${dir}test_wavs/0.wav", "${dir}test_wavs/trans.txt", "${dir}README.md",
        )
        val small = found(ModelDetector.detect(list, "sherpa-onnx-whisper-tiny.en.tar.bz2", ModelPrecision.SMALLER))
        assertEquals("whisper", small.architecture)
        assertEquals("${dir}tiny.en-encoder.int8.onnx", small.path(ModelRoles.ENCODER))
        assertEquals("${dir}tiny.en-decoder.int8.onnx", small.path(ModelRoles.DECODER))
        assertEquals("${dir}tiny.en-tokens.txt", small.path(ModelRoles.TOKENS))
        assertTrue("${dir}test_wavs/0.wav" in small.dropped)
        assertTrue("${dir}tiny.en-encoder.onnx" in small.dropped)

        val full = found(ModelDetector.detect(list, "sherpa-onnx-whisper-tiny.en.tar.bz2", ModelPrecision.ACCURATE))
        assertEquals("${dir}tiny.en-encoder.onnx", full.path(ModelRoles.ENCODER))
    }

    @Test
    fun offlineZipformerIsATransducer() {
        val dir = "sherpa-onnx-zipformer-en-2023-06-26/"
        val d = found(
            ModelDetector.detect(
                files(
                    "${dir}encoder-epoch-99-avg-1.int8.onnx", "${dir}decoder-epoch-99-avg-1.onnx", "${dir}joiner-epoch-99-avg-1.int8.onnx",
                    "${dir}encoder-epoch-99-avg-1.onnx", "${dir}joiner-epoch-99-avg-1.onnx", "${dir}tokens.txt", "${dir}bpe.model",
                ),
                "sherpa-onnx-zipformer-en-2023-06-26.tar.bz2", ModelPrecision.SMALLER,
            ),
        )
        assertEquals(AiTask.SPEECH_TO_TEXT, d.task)
        assertEquals("transducer", d.architecture)
        assertEquals("${dir}encoder-epoch-99-avg-1.int8.onnx", d.path(ModelRoles.ENCODER))
        // Only one decoder precision exists; it is kept whatever the preference.
        assertEquals("${dir}decoder-epoch-99-avg-1.onnx", d.path(ModelRoles.DECODER))
        assertEquals("${dir}bpe.model", d.path(ModelRoles.DATA))
    }

    @Test
    fun streamingModelsAreRefusedWithTheReason() {
        val dir = "sherpa-onnx-streaming-zipformer-en-20M-2023-02-17/"
        val d = ModelDetector.detect(
            files("${dir}encoder-epoch-99-avg-1.onnx", "${dir}decoder-epoch-99-avg-1.onnx", "${dir}joiner-epoch-99-avg-1.onnx", "${dir}tokens.txt"),
            "sherpa-onnx-streaming-zipformer-en-20M-2023-02-17.tar.bz2", ModelPrecision.SMALLER,
        )
        assertTrue(d is Detection.NotRecognised && "streaming" in d.reason)
    }

    @Test
    fun senseVoiceAndParaformerAreSingleFileModels() {
        val sv = found(
            ModelDetector.detect(
                files("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/model.int8.onnx", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/model.onnx", "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/tokens.txt"),
                "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17.tar.bz2", ModelPrecision.SMALLER,
            ),
        )
        assertEquals("sense_voice", sv.architecture)
        assertTrue(sv.path(ModelRoles.MODEL)!!.endsWith("model.int8.onnx"))
        val pf = found(ModelDetector.detect(files("p/model.onnx", "p/tokens.txt"), "sherpa-onnx-paraformer-en-2024-03-09.tar.bz2", ModelPrecision.SMALLER))
        assertEquals("paraformer", pf.architecture)
    }

    @Test
    fun piperAndKokoroAreTextToSpeech() {
        val piper = found(
            ModelDetector.detect(
                files("vits-piper-en_US-amy-low/en_US-amy-low.onnx", "vits-piper-en_US-amy-low/tokens.txt", "vits-piper-en_US-amy-low/espeak-ng-data/phontab", "vits-piper-en_US-amy-low/en_US-amy-low.onnx.json"),
                "vits-piper-en_US-amy-low.tar.bz2", ModelPrecision.SMALLER,
            ),
        )
        assertEquals(AiTask.TEXT_TO_SPEECH, piper.task)
        assertEquals("vits", piper.architecture)
        // espeak-ng data is no longer read by sherpa-onnx 2.x and is left out.
        assertTrue(piper.dropped.any { "espeak-ng-data" in it })

        val kokoro = found(
            ModelDetector.detect(
                files("kokoro-en-v0_19/model.onnx", "kokoro-en-v0_19/voices.bin", "kokoro-en-v0_19/tokens.txt", "kokoro-en-v0_19/lexicon-us-en.txt", "kokoro-en-v0_19/lexicon-gb-en.txt"),
                "kokoro-en-v0_19.tar.bz2", ModelPrecision.SMALLER,
            ),
        )
        assertEquals("kokoro", kokoro.architecture)
        assertEquals(2, kokoro.roles.count { it.first == ModelRoles.LEXICON })
    }

    @Test
    fun unknownFilesGiveAReadableReason() {
        val tflite = ModelDetector.detect(files("selfie_segmenter.tflite"), "selfie_segmenter.tflite", ModelPrecision.SMALLER)
        assertTrue(tflite is Detection.NotRecognised && "MediaPipe metadata" in tflite.reason)
        val odd = ModelDetector.detect(files("a.onnx", "b.onnx"), "stuff.zip", ModelPrecision.SMALLER)
        assertTrue(odd is Detection.NotRecognised && "a.onnx" in odd.reason)
        val whisperNoTokens = ModelDetector.detect(files("w/tiny-encoder.onnx", "w/tiny-decoder.onnx"), "whisper-tiny.tar.bz2", ModelPrecision.SMALLER)
        assertTrue(whisperNoTokens is Detection.NotRecognised && "tokens.txt" in whisperNoTokens.reason)
        val nothing = ModelDetector.detect(files("README.md", "test_wavs/0.wav"), "x.zip", ModelPrecision.SMALLER)
        assertTrue(nothing is Detection.NotRecognised)
    }

    @Test
    fun displayNameDropsArchiveExtensionsAndThePrefix() {
        assertEquals("whisper-tiny.en", ModelDetector.displayName("sherpa-onnx-whisper-tiny.en.tar.bz2"))
        assertEquals("silero_vad", ModelDetector.displayName("silero_vad.onnx"))
        assertEquals("kokoro-en-v0_19", ModelDetector.displayName("/x/kokoro-en-v0_19.zip"))
    }
}
