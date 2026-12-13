package com.vedit.core.model.ai

import kotlinx.serialization.Serializable

/** The inference library a model runs on (CLAUDE.md "AI"): sherpa-onnx for speech, MediaPipe Tasks for pictures. */
@Serializable
enum class AiRuntime(val label: String) {
    SHERPA_ONNX("sherpa-onnx"),
    MEDIAPIPE("MediaPipe"),
}

/** What a model is for (AI-01). Each imported model does exactly one of these. */
@Serializable
enum class AiTask(val label: String, val runtime: AiRuntime) {
    SPEECH_TO_TEXT("Speech to text", AiRuntime.SHERPA_ONNX),
    VOICE_ACTIVITY("Voice activity", AiRuntime.SHERPA_ONNX),
    TEXT_TO_SPEECH("Text to speech", AiRuntime.SHERPA_ONNX),
    SPEECH_ENHANCEMENT("Noise reduction", AiRuntime.SHERPA_ONNX),
    IMAGE_SEGMENTATION("Subject segmentation", AiRuntime.MEDIAPIPE),
    FACE_DETECTION("Face detection", AiRuntime.MEDIAPIPE),
    OBJECT_DETECTION("Object detection", AiRuntime.MEDIAPIPE),
    /** FX-16: MediaPipe Pose Landmarker (`pose_landmarker_*.task`), 33 body points per frame for arm and leg effects. */
    POSE_LANDMARKS("Body pose", AiRuntime.MEDIAPIPE),
}

/** Where a model runs (AI-09). Every model runs on the CPU; GPU is offered only where its library can report a failure. */
@Serializable
enum class Accelerator(val label: String) {
    CPU("CPU"),
    GPU("GPU"),
}

/**
 * The model's preference between files a model ships in two precisions (SET-07 "quality"): sherpa-onnx archives
 * often hold both `*.int8.onnx` and full-precision files.
 */
@Serializable
enum class ModelPrecision(val label: String) {
    /** int8 files: about a quarter of the size and memory, usually a little less accurate. */
    SMALLER("Smaller and faster"),
    /** Full-precision files where the archive has them. */
    ACCURATE("Most accurate"),
}

/** One file of an imported model, relative to the model's folder, with what it is for and its SHA-256. */
@Serializable
data class AiModelFile(
    /** The part it plays, for example `encoder`, `tokens` or `data` (see [ModelRoles]). */
    val role: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
)

/** What the last load of a model in the AI engine showed (AI-01 "requirements"). */
@Serializable
data class ModelLoadCheck(
    val atMs: Long,
    val ok: Boolean,
    /** Readable result: the load time and memory, or the reason it failed. */
    val message: String,
    val loadMs: Long? = null,
    val accelerator: Accelerator = Accelerator.CPU,
)

/**
 * The manifest of one imported model (CLAUDE.md "AI": name, size, checksum, RAM needed, accelerator), stored as
 * `models/<id>/model.json`. The files listed are the only ones kept from what was imported.
 */
@Serializable
data class AiModelManifest(
    val schemaVersion: Int = SCHEMA_VERSION,
    val id: String,
    val name: String,
    val task: AiTask,
    /** The model family inside the task, for example `transducer`, `whisper`, `silero`, `vits` ([ModelDetector]). */
    val architecture: String,
    val files: List<AiModelFile>,
    /** Total bytes of [files]. */
    val sizeBytes: Long,
    /** SHA-256 over the files' own hashes in path order ([ModelChecks.combinedChecksum]). */
    val checksum: String,
    /** Estimated memory needed while loaded ([ModelChecks.ramEstimate]); replaced by [ramMeasuredBytes] once loaded. */
    val ramEstimateBytes: Long,
    /** The AI engine's memory growth when this model was last loaded, or null before the first load. */
    val ramMeasuredBytes: Long? = null,
    val accelerator: Accelerator = Accelerator.CPU,
    val importedAtMs: Long,
    /** The file name(s) the owner picked. */
    val source: String,
    val lastCheck: ModelLoadCheck? = null,
) {
    /** Memory to plan for: measured when known, else the estimate. */
    val ramNeededBytes: Long get() = ramMeasuredBytes ?: ramEstimateBytes

    /** The file playing [role], if any. */
    fun file(role: String): AiModelFile? = files.firstOrNull { it.role == role }

    /** A model at or above this size counts as "large": only one is loaded at a time (AI-02). */
    val large: Boolean get() = ramNeededBytes >= LARGE_BYTES

    companion object {
        const val SCHEMA_VERSION = 1
        const val LARGE_BYTES = 48L * 1024 * 1024
    }
}

/** The file roles a model's runtime needs, by architecture. */
object ModelRoles {
    const val MODEL = "model"
    const val ENCODER = "encoder"
    const val DECODER = "decoder"
    const val JOINER = "joiner"
    const val TOKENS = "tokens"
    const val PREPROCESSOR = "preprocessor"
    const val UNCACHED_DECODER = "uncached_decoder"
    const val CACHED_DECODER = "cached_decoder"
    const val MERGED_DECODER = "merged_decoder"
    const val VOICES = "voices"
    const val LEXICON = "lexicon"
    /** Any further file the model reads from its folder (dictionaries, rule files, phoneme data). */
    const val DATA = "data"
}
