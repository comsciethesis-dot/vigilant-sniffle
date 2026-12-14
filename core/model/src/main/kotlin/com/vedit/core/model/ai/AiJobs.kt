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
    /** Find where people speak in [input] (AI-04) with voice activity model [vadModelId]; writes a [SpeechFound] to [resultPath]. */
    @Serializable @SerialName("find_speech")
    data class FindSpeech(override val id: String, val input: AiAudioInput, val vadModelId: String, val resultPath: String) : AiJob {
        override val label: String get() = "Finding speech in ${input.name}"
    }

    /**
     * Turn the speech in [input] into text with word times (AI-03): [vadModelId] splits it into stretches of speech,
     * [asrModelId] recognises each. Writes a [Transcript] to [resultPath].
     */
    @Serializable @SerialName("transcribe")
    data class Transcribe(
        override val id: String, val input: AiAudioInput, val asrModelId: String, val vadModelId: String, val threads: Int, val resultPath: String,
        /** Whisper's language code for every piece; null or "" hears the longest piece first and uses its language. */
        val language: String? = null,
    ) : AiJob {
        override val label: String get() = "Making captions for ${input.name}"
    }

    /** Speak [text] with text-to-speech model [modelId] (AI-08) into the WAV file [outPath]. */
    @Serializable @SerialName("speak")
    data class Speak(
        override val id: String, val text: String, val modelId: String, val speaker: Int, val speed: Float, val threads: Int, val outPath: String,
    ) : AiJob {
        override val label: String get() = "Reading the text aloud"
    }

    /** Write a copy of [input]'s sound with the noise taken out (AI-10) by model [modelId] to the WAV file [outPath]. */
    @Serializable @SerialName("denoise")
    data class Denoise(override val id: String, val input: AiAudioInput, val modelId: String, val threads: Int, val outPath: String) : AiJob {
        override val label: String get() = "Reducing noise in ${input.name}"
    }

    /**
     * Cut the subject of picture [input] out of its background (AI-05) with segmentation model [modelId]: a PNG with
     * transparency written to [outPath]; the picture itself is only read.
     */
    @Serializable @SerialName("remove_background")
    data class RemoveBackground(override val id: String, val input: AiImageInput, val modelId: String, val outPath: String) : AiJob {
        override val label: String get() = "Removing the background of ${input.name}"
    }

    /**
     * Cut the subject of video [input] out of its background (AI-06) with segmentation model [modelId], from source time
     * [fromUs] to [untilUs]: a packed-alpha MP4 (picture and alpha in each frame, no sound) written to [outPath], and a
     * [VideoCutout] to [resultPath]. The video itself is only read.
     */
    @Serializable @SerialName("remove_video_background")
    data class RemoveVideoBackground(
        override val id: String,
        val input: AiImageInput,
        val modelId: String,
        val outPath: String,
        val resultPath: String,
        val fromUs: Long,
        val untilUs: Long,
    ) : AiJob {
        override val label: String get() = "Removing the background of ${input.name}"
    }

    /**
     * Reverse (VID-15): [fromUs]..[untilUs] of video [input], picture and sound, played backwards into an MP4 at
     * [outPath]; writes [ReversedVideo] to [resultPath]. Uses no model: it runs in the engine's media-job service.
     */
    @Serializable @SerialName("reverse_video")
    data class ReverseVideo(
        override val id: String,
        val input: AiImageInput,
        val outPath: String,
        val resultPath: String,
        val fromUs: Long,
        val untilUs: Long,
    ) : AiJob {
        override val label: String get() = "Reversing ${input.name}"
    }

    /** Hard cuts in [fromUs]..[untilUs] of video [input] (VID-13, [SceneDetector]); writes [ScenesFound] to [resultPath]. Uses no model. */
    @Serializable @SerialName("find_scenes")
    data class FindScenes(override val id: String, val input: AiImageInput, val fromUs: Long, val untilUs: Long, val resultPath: String) : AiJob {
        override val label: String get() = "Finding scenes in ${input.name}"
    }

    /** Camera shake in [fromUs]..[untilUs] of video [input] (VID-16, `MotionEstimator`); writes [CameraMotion] to [resultPath]. Uses no model. */
    @Serializable @SerialName("analyse_shake")
    data class AnalyseShake(override val id: String, val input: AiImageInput, val fromUs: Long, val untilUs: Long, val resultPath: String) : AiJob {
        override val label: String get() = "Measuring the shake in ${input.name}"
    }

    /**
     * Follows the spot at ([x], [y]) (fractions of the upright picture) of video [input] from [fromUs] to [untilUs]
     * (VID-18, `PointTracker`), [box] the spot's size as a fraction of the picture's width; writes [SpotPath] to [resultPath].
     */
    @Serializable @SerialName("track_spot")
    data class TrackSpot(
        override val id: String, val input: AiImageInput, val fromUs: Long, val untilUs: Long, val x: Double, val y: Double, val box: Double, val resultPath: String,
    ) : AiJob {
        override val label: String get() = "Tracking a spot in ${input.name}"
    }

    /** Where the main subject is (AI-12) in [fromUs]..[untilUs] of video [input], by detection model [modelId]; writes [SpotPath] to [resultPath]. */
    @Serializable @SerialName("find_subject")
    data class FindSubject(override val id: String, val input: AiImageInput, val fromUs: Long, val untilUs: Long, val modelId: String, val resultPath: String) : AiJob {
        override val label: String get() = "Finding the subject in ${input.name}"
    }

    /**
     * The person's 33 body points (FX-16) in every frame of [fromUs]..[untilUs] of video [input], by pose model
     * [modelId]: a [PoseTrack] file at [outPath] (times are [input]'s source times) and a [PoseTracked] to [resultPath].
     * [packed] says the video is a packed-alpha cut-out (AI-06), whose picture part alone is looked at. The video is only read.
     */
    @Serializable @SerialName("track_pose")
    data class TrackPose(
        override val id: String,
        val input: AiImageInput,
        val fromUs: Long,
        val untilUs: Long,
        val modelId: String,
        val outPath: String,
        val resultPath: String,
        val packed: com.vedit.core.model.PackedAlpha? = null,
    ) : AiJob {
        override val label: String get() = "Tracking arms and legs in ${input.name}"
    }

    /** Sound level and motion in half-second windows of [fromUs]..[untilUs] of video [input] (AI-13, [Highlights]); writes [HighlightMeasures] to [resultPath]. Uses no model. */
    @Serializable @SerialName("find_highlights")
    data class FindHighlights(override val id: String, val input: AiImageInput, val fromUs: Long, val untilUs: Long, val resultPath: String) : AiJob {
        override val label: String get() = "Finding the highlights in ${input.name}"
    }

    /**
     * Sample pixels of [input] for auto enhance (AI-14, `AutoEnhance`): of a photo, or of eight frames spread over
     * [fromUs]..[untilUs] of a video; writes [ColorSamples] to [resultPath]. Uses no model.
     */
    @Serializable @SerialName("sample_colors")
    data class SampleColors(override val id: String, val input: AiImageInput, val photo: Boolean, val fromUs: Long, val untilUs: Long, val resultPath: String) : AiJob {
        override val label: String get() = "Looking at the colours of ${input.name}"
    }

    /** Beats in [input] (AUD-15, [BeatTracker]); writes [BeatsFound] to [resultPath]. Uses no model. */
    @Serializable @SerialName("find_beats")
    data class FindBeats(override val id: String, val input: AiAudioInput, val resultPath: String) : AiJob {
        override val label: String get() = "Finding the beat in ${input.name}"
    }

    /** How [other] lines up with [reference] (AUD-16, [SoundAlign]); writes [SoundLineUp] to [resultPath]. Uses no model. */
    @Serializable @SerialName("align_sound")
    data class AlignSound(override val id: String, val reference: AiAudioInput, val other: AiAudioInput, val resultPath: String) : AiJob {
        override val label: String get() = "Lining up ${other.name} with ${reference.name}"
    }

    /** Find faces or objects in picture [input] (AI-07) with detection model [modelId]; writes [Detections] to [resultPath]. */
    @Serializable @SerialName("detect")
    data class Detect(override val id: String, val input: AiImageInput, val modelId: String, val resultPath: String) : AiJob {
        override val label: String get() = "Looking for faces and objects in ${input.name}"
    }

    /** Run picture model [modelId] on [accelerator] from now on (AI-09), after a test load there; refused if it fails. */
    @Serializable @SerialName("accelerator")
    data class SetAccelerator(override val id: String, val modelId: String, val accelerator: Accelerator) : AiJob {
        override val label: String get() = "Trying the model on the ${accelerator.label}"
    }
}

/**
 * What a video cut-out (AI-06) wrote: how its frames are packed, the picture part's coded size, the source time of its
 * first frame (its frame at 0 shows that moment of the original), its length, frames, and how much of the picture was
 * kept on average.
 */
@Serializable
data class VideoCutout(
    val layout: com.vedit.core.model.PackedAlpha,
    val pictureWidth: Int,
    val pictureHeight: Int,
    val rotationDegrees: Int,
    val firstFrameUs: Long,
    val durationUs: Long,
    val frames: Int,
    val subjectShare: Double,
) {
    /** One frame's length, on average (what [com.vedit.core.model.timeline.CutoutEdits.show] allows as a late start). */
    val frameUs: Long get() = durationUs / frames.coerceAtLeast(1)
}

/** What a reversal (VID-15) wrote: its length, its picture frames, and whether it has the sound too. */
@Serializable
data class ReversedVideo(val durationUs: Long, val frames: Int, val hasSound: Boolean, val soundProblem: String? = null)

/** A picture to work on: its content URI and name. */
@Serializable
data class AiImageInput(val uri: String, val name: String)

/** A stretch of a file's sound to work on: content URI, name, and the range in microseconds of the source media. */
@Serializable
data class AiAudioInput(val uri: String, val name: String, val startUs: Long, val endUs: Long)

/** What [AiJob.FindSpeech] found: the stretches with speech, in source microseconds. */
@Serializable
data class SpeechFound(val speech: List<SourceSpan>, val fromUs: Long, val toUs: Long)

/** What [AiJob.Transcribe] heard, in source microseconds, and the model that heard it. */
@Serializable
data class Transcript(val segments: List<RecognizedSegment>, val modelName: String)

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

/** What [AiJob.FindBeats] found: beat times in source microseconds of the input's file, and the tempo (null: no steady beat). */
@Serializable
data class BeatsFound(val beatsUs: List<Long>, val bpm: Double?)

/**
 * What [AiJob.AlignSound] found: the other file at `otherFromUs + y` sounds like the reference file at
 * `referenceFromUs + y + lagUs`; null [lagUs] when no clear match. [score] and [margin] as in [SoundAlign.Match].
 */
@Serializable
data class SoundLineUp(val referenceFromUs: Long, val otherFromUs: Long, val lagUs: Long?, val score: Double, val margin: Double)

/** What [AiJob.FindScenes] found: where each new scene starts, in source microseconds, after looking at [frames] frames. */
@Serializable
data class ScenesFound(val cutsUs: List<Long>, val frames: Int)

/**
 * What [AiJob.AnalyseShake] measured on [width]×[height] pictures: for each frame (source times [timesUs]) the motion
 * from the frame before, [dx] and [dy] in 1/100 pixel and [turn] in microradians (the first is 0).
 */
@Serializable
data class CameraMotion(val width: Int, val height: Int, val timesUs: List<Long>, val dx: List<Int>, val dy: List<Int>, val turn: List<Int>)

/**
 * A spot's path (VID-18, AI-12): at source times [timesUs], its place in 1/100 000 of the upright picture's width ([xs])
 * and height ([ys]). [lostAtUs]: where tracking lost it, or null. [found]: frames where it was seen (AI-12).
 */
@Serializable
data class SpotPath(val timesUs: List<Long>, val xs: List<Int>, val ys: List<Int>, val lostAtUs: Long? = null, val found: Int = 0, val looked: Int = 0)

/** Pixels sampled for auto enhance (AI-14), as packed 0xRRGGBB, from [frames] pictures. */
@Serializable
data class ColorSamples(val rgb: List<Int>, val frames: Int)

/** What [AiJob.TrackPose] found (FX-16): in how many of the frames it looked at a person was tracked. */
@Serializable
data class PoseTracked(val found: Int, val looked: Int)
