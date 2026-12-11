package com.vedit.core.model.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A job for the AI engine (AI-02), which runs in its own process (`:ai`) so a model that crashes its native
 * library, or runs the phone out of memory, can't take the editor with it. Jobs are sent as JSON and run one at a
 * time; every job reports progress and can be cancelled.
 */
@Serializable
sealed interface AiJob {
    val id: String
    /** What the job does, in words, for the progress line and notification. */
    val label: String

    /** Import a model from the files the owner picked ([sources]: content URIs with names and sizes), then test-load it. */
    @Serializable @SerialName("import")
    data class ImportModel(override val id: String, val sources: List<AiSource>, val precision: ModelPrecision, val threads: Int) : AiJob {
        override val label: String get() = "Importing ${sources.firstOrNull()?.name ?: "model"}"
    }

    /** Load model [modelId] fresh, measure the time and memory it takes, record the result in its manifest. */
    @Serializable @SerialName("test")
    data class TestLoad(override val id: String, val modelId: String, val threads: Int) : AiJob {
        override val label: String get() = "Checking that the model loads"
    }

    /** Re-hash every file of model [modelId] against its manifest. */
    @Serializable @SerialName("verify")
    data class Verify(override val id: String, val modelId: String) : AiJob {
        override val label: String get() = "Checking the model's files"
    }

    @Serializable @SerialName("rename")
    data class Rename(override val id: String, val modelId: String, val name: String) : AiJob {
        override val label: String get() = "Renaming the model"
    }

    @Serializable @SerialName("remove")
    data class Remove(override val id: String, val modelId: String) : AiJob {
        override val label: String get() = "Removing the model"
    }
}

/** A file the owner picked, as a content URI the app may read. */
@Serializable
data class AiSource(val uri: String, val name: String, val bytes: Long)

/** What the AI engine reports about a job. */
@Serializable
sealed interface AiEvent {
    val jobId: String

    @Serializable @SerialName("started")
    data class Started(override val jobId: String) : AiEvent

    /** [fraction] in 0..1, or null when the share done isn't known. */
    @Serializable @SerialName("progress")
    data class Progress(override val jobId: String, val fraction: Float?, val text: String) : AiEvent

    /** Done: [message] says what happened; [modelId] is the model it concerned; [resultPath] a file with the job's output, if any. */
    @Serializable @SerialName("finished")
    data class Finished(override val jobId: String, val message: String, val modelId: String? = null, val resultPath: String? = null) : AiEvent

    @Serializable @SerialName("failed")
    data class Failed(override val jobId: String, val reason: String) : AiEvent

    @Serializable @SerialName("cancelled")
    data class Cancelled(override val jobId: String) : AiEvent
}

/** The JSON used between the app and the AI engine. */
object AiWire {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; classDiscriminator = "type" }
    fun encode(job: AiJob): String = json.encodeToString(AiJob.serializer(), job)
    fun decodeJob(s: String): AiJob = json.decodeFromString(AiJob.serializer(), s)
    fun encode(event: AiEvent): String = json.encodeToString(AiEvent.serializer(), event)
    fun decodeEvent(s: String): AiEvent = json.decodeFromString(AiEvent.serializer(), s)
}
