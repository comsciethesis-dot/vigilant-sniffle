package com.vedit.ai.speech

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserDpdfNetModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OfflineWenetCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.TenVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiRuntime
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelRoles
import java.io.File

/** A model loaded in the AI engine. [close] frees its native memory. */
sealed class LoadedModel(val manifest: AiModelManifest) : AutoCloseable {
    class Recognizer(manifest: AiModelManifest, val recognizer: OfflineRecognizer) : LoadedModel(manifest) {
        override fun close() = recognizer.release()
    }
    class VoiceActivity(manifest: AiModelManifest, val config: VadModelConfig, val vad: Vad) : LoadedModel(manifest) {
        override fun close() = vad.release()
    }
    class Speech(manifest: AiModelManifest, val tts: OfflineTts) : LoadedModel(manifest) {
        override fun close() = tts.release()
    }
    class Denoiser(manifest: AiModelManifest, val denoiser: OfflineSpeechDenoiser) : LoadedModel(manifest) {
        override fun close() = denoiser.release()
    }
}

/**
 * Builds sherpa-onnx's configuration for an imported model from its manifest (roles → absolute paths) and loads it
 * on the CPU (AI-09: sherpa-onnx can't report when an accelerated path falls back to the CPU, so only the CPU is
 * offered for speech models). sherpa-onnx validates the files first and answers a configuration it can't use with
 * an exception; some other mismatches end the process, which is why this runs only in the AI engine's process.
 */
object SherpaModels {
    /** sherpa-onnx's voice activity models expect 16 kHz mono. */
    const val VAD_SAMPLE_RATE = 16_000

    fun load(m: AiModelManifest, dir: File, threads: Int): LoadedModel {
        require(m.task.runtime == AiRuntime.SHERPA_ONNX) { "${m.name} is not a sherpa-onnx model" }
        val p = Paths(m, dir)
        val n = threads.coerceIn(1, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        return when (m.task) {
            AiTask.SPEECH_TO_TEXT -> LoadedModel.Recognizer(m, OfflineRecognizer(null, recognizerConfig(m, p, n)))
            AiTask.VOICE_ACTIVITY -> vadConfig(m, p).let { c -> LoadedModel.VoiceActivity(m, c, Vad(null, c)) }
            AiTask.TEXT_TO_SPEECH -> LoadedModel.Speech(m, OfflineTts(null, ttsConfig(m, p, n)))
            AiTask.SPEECH_ENHANCEMENT -> LoadedModel.Denoiser(m, OfflineSpeechDenoiser(null, denoiserConfig(m, p, n)))
            else -> throw IllegalArgumentException("${m.task.label} is not a speech task")
        }
    }

    private class Paths(val m: AiModelManifest, val dir: File) {
        fun of(role: String): String = m.file(role)?.let { File(dir, it.path).absolutePath } ?: ""
        fun all(role: String, suffix: String = ""): String =
            m.files.filter { it.role == role && it.path.endsWith(suffix) }.joinToString(",") { File(dir, it.path).absolutePath }
    }

    private fun recognizerConfig(m: AiModelManifest, p: Paths, threads: Int): OfflineRecognizerConfig {
        val model = OfflineModelConfig(numThreads = threads, provider = "cpu", tokens = p.of(ModelRoles.TOKENS))
        when (m.architecture) {
            "transducer" -> model.transducer = OfflineTransducerModelConfig(encoder = p.of(ModelRoles.ENCODER), decoder = p.of(ModelRoles.DECODER), joiner = p.of(ModelRoles.JOINER))
            "whisper" -> model.whisper = OfflineWhisperModelConfig(
                encoder = p.of(ModelRoles.ENCODER), decoder = p.of(ModelRoles.DECODER),
                // English-only Whisper models (".en") ignore the language; multilingual ones detect it when it is empty.
                language = if (englishOnly(m)) "en" else "",
                enableTokenTimestamps = true,
            )
            "moonshine" -> model.moonshine = OfflineMoonshineModelConfig(
                preprocessor = p.of(ModelRoles.PREPROCESSOR), encoder = p.of(ModelRoles.ENCODER),
                uncachedDecoder = p.of(ModelRoles.UNCACHED_DECODER), cachedDecoder = p.of(ModelRoles.CACHED_DECODER), mergedDecoder = p.of(ModelRoles.MERGED_DECODER),
            )
            "sense_voice" -> model.senseVoice = OfflineSenseVoiceModelConfig(model = p.of(ModelRoles.MODEL), language = "", useInverseTextNormalization = true)
            "paraformer" -> model.paraformer = OfflineParaformerModelConfig(model = p.of(ModelRoles.MODEL))
            "nemo_ctc" -> model.nemo = OfflineNemoEncDecCtcModelConfig(model = p.of(ModelRoles.MODEL))
            "zipformer_ctc" -> model.zipformerCtc = OfflineZipformerCtcModelConfig(model = p.of(ModelRoles.MODEL))
            "wenet_ctc" -> model.wenetCtc = OfflineWenetCtcModelConfig(model = p.of(ModelRoles.MODEL))
            else -> throw IllegalArgumentException("Unknown speech-to-text model type \"${m.architecture}\"")
        }
        return OfflineRecognizerConfig(modelConfig = model)
    }

    /** True for English-only Whisper models, named "*.en" by their makers. */
    fun englishOnly(m: AiModelManifest): Boolean =
        m.source.lowercase().contains(".en") || m.files.any { it.path.lowercase().contains(".en-") }

    private fun vadConfig(m: AiModelManifest, p: Paths): VadModelConfig = when (m.architecture) {
        "silero" -> VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = p.of(ModelRoles.MODEL), threshold = 0.5f, minSilenceDuration = 0.25f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 20f),
            sampleRate = VAD_SAMPLE_RATE, numThreads = 1, provider = "cpu")
        "ten" -> VadModelConfig(tenVadModelConfig = TenVadModelConfig(model = p.of(ModelRoles.MODEL), threshold = 0.5f, minSilenceDuration = 0.25f, minSpeechDuration = 0.25f, windowSize = 256, maxSpeechDuration = 20f),
            sampleRate = VAD_SAMPLE_RATE, numThreads = 1, provider = "cpu")
        else -> throw IllegalArgumentException("Unknown voice activity model type \"${m.architecture}\"")
    }

    private fun ttsConfig(m: AiModelManifest, p: Paths, threads: Int): OfflineTtsConfig {
        val model = OfflineTtsModelConfig(numThreads = threads, provider = "cpu")
        val lexicon = p.all(ModelRoles.LEXICON)
        when (m.architecture) {
            "vits" -> model.vits = OfflineTtsVitsModelConfig(model = p.of(ModelRoles.MODEL), lexicon = lexicon, tokens = p.of(ModelRoles.TOKENS))
            "kokoro" -> model.kokoro = OfflineTtsKokoroModelConfig(model = p.of(ModelRoles.MODEL), voices = p.of(ModelRoles.VOICES), tokens = p.of(ModelRoles.TOKENS), lexicon = lexicon)
            "kitten" -> model.kitten = OfflineTtsKittenModelConfig(model = p.of(ModelRoles.MODEL), voices = p.of(ModelRoles.VOICES), tokens = p.of(ModelRoles.TOKENS), lexicon = lexicon)
            else -> throw IllegalArgumentException("Unknown text-to-speech model type \"${m.architecture}\"")
        }
        return OfflineTtsConfig(model = model, ruleFsts = p.all(ModelRoles.DATA, ".fst"), ruleFars = p.all(ModelRoles.DATA, ".far"))
    }

    private fun denoiserConfig(m: AiModelManifest, p: Paths, threads: Int): OfflineSpeechDenoiserConfig {
        val model = OfflineSpeechDenoiserModelConfig(numThreads = threads, provider = "cpu")
        when (m.architecture) {
            "gtcrn" -> model.gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(model = p.of(ModelRoles.MODEL))
            "dpdfnet" -> model.dpdfnet = OfflineSpeechDenoiserDpdfNetModelConfig(model = p.of(ModelRoles.MODEL))
            else -> throw IllegalArgumentException("Unknown noise reduction model type \"${m.architecture}\"")
        }
        return OfflineSpeechDenoiserConfig(model = model)
    }
}
