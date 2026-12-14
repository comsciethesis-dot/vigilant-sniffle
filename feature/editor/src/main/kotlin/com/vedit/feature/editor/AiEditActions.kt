package com.vedit.feature.editor

import com.vedit.ai.runtime.AiClient
import com.vedit.ai.runtime.AiJobState
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import com.vedit.core.model.MediaType
import com.vedit.core.model.ai.AiAudioInput
import com.vedit.core.model.ai.AiImageInput
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.AiWire
import com.vedit.core.model.ai.CaptionLanguages
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.Silences
import com.vedit.core.model.ai.SourceSpan
import com.vedit.core.model.ai.SpeechFound
import com.vedit.core.model.ai.SpeechText
import com.vedit.core.model.ai.Transcript
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.CaptionEdits
import com.vedit.core.model.timeline.CleanedSoundEdits
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.CutoutEdits
import com.vedit.core.model.ai.VideoCutout
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.RecordingEdits
import com.vedit.core.model.timeline.ReplaceEdits
import com.vedit.feature.media.MediaLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pauses found in a clip (AI-04), shown as suggestions before anything is cut. */
data class PauseSuggestions(val clipId: String, val speech: List<SourceSpan>, val fromUs: Long, val toUs: Long, val minUs: Long = Silences.DEFAULT_MIN_US) {
    val gaps: List<SourceSpan> get() = Silences.gaps(speech, fromUs, toUs, minUs)
    val totalUs: Long get() = gaps.sumOf { it.endUs - it.startUs }
}

/**
 * The editor's AI tools (Milestone 7 Part B), each run by the AI engine in its own process: Auto captions (AI-03),
 * Cut pauses (AI-04), Read aloud (AI-08), Reduce noise (AI-10) and, from Part C, Remove background (AI-05). A tool shows only when the models it needs are
 * imported in AI Studio. The job's progress shows over the preview with Cancel; the result becomes one undoable edit.
 */
class AiEditActions internal constructor(internal val vm: EditorViewModel, internal val client: AiClient, internal val library: MediaLibrary) {
    /** The imported models, read when the editor opens and after each job. */
    val models = MutableStateFlow<List<AiModelManifest>>(emptyList())
    /** The editor's running AI job; null when none. */
    val running = MutableStateFlow<AiJobState?>(null)
    /** Pauses found and waiting for the owner's choice; null when none. */
    val pauses = MutableStateFlow<PauseSuggestions?>(null)
    /** Scene changes found in a clip (VID-13), shown as suggestions; null when none are shown. */
    val scenes = MutableStateFlow<SceneSuggestions?>(null)
    /** Highlights found in a clip (AI-13), shown on the Highlights level. */
    val highlights = MutableStateFlow<HighlightChoice?>(null)
    /** Camera shake measured per clip part (VID-16), so another strength needs no new measurement. */
    internal val shakeCache = HashMap<String, com.vedit.core.model.ai.CameraMotion>()

    fun has(vararg tasks: AiTask): Boolean = tasks.all { t -> models.value.any { it.task == t } }

    suspend fun refresh() {
        models.value = withContext(Dispatchers.IO) { runCatching { client.models.list() }.getOrDefault(emptyList()) }
    }

    internal suspend fun modelFor(task: AiTask): AiModelManifest? =
        ModelChecks.defaultFor(task, models.value, vm.settingsRepository.current().aiDefaultModels[task])

    /** The selected clip with sound (a video's linked sound counts), and its file. */
    private fun soundClip(): Pair<Clip, AiAudioInput>? {
        val m = vm.session?.manifest?.value ?: return null
        val clip = AudioEdits.soundClips(m.timeline, vm.view.value.selection).firstOrNull() ?: return null
        val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return null
        if (item.id in vm.missing.value) { vm.showMessage("\"${item.displayName}\" is offline. Relink it first."); return null }
        return clip to AiAudioInput(item.uri, item.displayName, clip.sourceInUs, Silences.toSource(clip, clip.endUs))
    }

    private fun resultFile(id: String): File = File(vm.context.cacheDir, "ai-results/$id.json")

    /** Runs [job] while showing its progress; the ended state, or null if the engine was not reached. */
    internal suspend fun run(job: AiJob): AiJobState? {
        if (running.value != null) { vm.showMessage("An AI job is already running. Wait for it or cancel it."); return null }
        vm.pause()
        running.value = AiJobState(job)
        client.submit(job)
        return try {
            val follow = vm.launchJob { client.jobs.collect { list -> list.firstOrNull { it.job.id == job.id }?.let { running.value = it } } }
            val end = client.await(job.id)
            follow.cancel()
            client.dismiss(job.id)
            when (end.status) {
                AiJobState.Status.DONE -> end
                AiJobState.Status.CANCELLED -> { vm.showInfo("Cancelled."); null }
                else -> { vm.showMessage(end.message ?: "The AI engine stopped."); null }
            }
        } finally {
            running.value = null
            refresh()
        }
    }

    fun cancel() { running.value?.let { client.cancel(it.job.id) } }

    /**
     * The Auto captions tool (AI-03): with a multilingual Whisper it opens the language level ([ClipLevel.CAPTIONS]),
     * where each language starts the captions; any other model starts them at once.
     */
    fun captionsTool() = vm.launch {
        val asr = modelFor(AiTask.SPEECH_TO_TEXT)
        if (asr != null && CaptionLanguages.multilingualWhisper(asr)) vm.visual.open(ClipLevel.CAPTIONS) else captions(null)
    }

    /**
     * Auto captions (AI-03): the selected clip's speech as cues on a new subtitle track. [language] is a Whisper
     * language code ("" for Auto), remembered for next time; null for models that take no language.
     */
    fun captions(language: String?) = vm.launch {
        if (vm.view.value.clipLevel == ClipLevel.CAPTIONS) vm.visual.open(null)
        if (language != null) vm.settingsRepository.setCaptionLanguage(language)
        val (clip, input) = soundClip() ?: return@launch
        val asr = modelFor(AiTask.SPEECH_TO_TEXT) ?: return@launch vm.showMessage("Import a speech-to-text model in AI Studio first.")
        val vad = modelFor(AiTask.VOICE_ACTIVITY) ?: return@launch vm.showMessage("Import a voice activity model (for example silero_vad.onnx) in AI Studio first: it splits the speech into lines.")
        val id = client.newId()
        val out = resultFile(id)
        val threads = vm.settingsRepository.current().aiThreads
        val end = run(AiJob.Transcribe(id, input, asr.id, vad.id, threads, out.path, language)) ?: return@launch
        val transcript = withContext(Dispatchers.IO) { readAndDelete(out) { AiWire.json.decodeFromString(Transcript.serializer(), it) } }
            ?: return@launch vm.showMessage("The captions could not be read back.")
        val cues = SpeechText.cues(transcript.segments)
        if (vm.edit { t, fm -> CaptionEdits.add(t, fm, clip.id, cues, "Captions") }) {
            val measured = transcript.segments.any { it.words.isNotEmpty() }
            vm.showInfo("Added ${cues.size} captions. ${if (measured) "Word times come from ${transcript.modelName}." else "${transcript.modelName} gives no word times, so they are estimated."} ${end.message.orEmpty()}".trim())
        }
    }

    /** Cut pauses (AI-04), step one: find the speech in the selected clip and show the pauses as suggestions. */
    fun findPauses() = vm.launch {
        val (clip, input) = soundClip() ?: return@launch
        val vad = modelFor(AiTask.VOICE_ACTIVITY) ?: return@launch vm.showMessage("Import a voice activity model in AI Studio first.")
        val id = client.newId()
        val out = resultFile(id)
        run(AiJob.FindSpeech(id, input, vad.id, out.path)) ?: return@launch
        val found = withContext(Dispatchers.IO) { readAndDelete(out) { AiWire.json.decodeFromString(SpeechFound.serializer(), it) } }
            ?: return@launch vm.showMessage("The pauses could not be read back.")
        pauses.value = PauseSuggestions(clip.id, found.speech, found.fromUs, found.toUs)
        vm.visual.open(ClipLevel.PAUSES)
    }

    fun setPauseLength(minUs: Long) { pauses.value = pauses.value?.copy(minUs = minUs) }

    /** Cut pauses, step two: cut the suggested pauses and close the gaps, one undoable edit. */
    fun cutPauses() {
        val p = pauses.value ?: return
        val gaps = p.gaps
        if (vm.edit { t, fm -> Silences.cut(t, fm, p.clipId, gaps) }) {
            vm.showInfo("Cut ${gaps.size} pauses (${"%.1f".format(Locale.ROOT, p.totalUs / 1e6)} s).")
            closePauses()
        }
    }

    fun closePauses() {
        pauses.value = null
        if (vm.view.value.clipLevel == ClipLevel.PAUSES) vm.visual.open(null)
    }

    /** Reduce noise (AI-10): a cleaned copy of the clip's sound replaces it on the same track; the original file is kept. */
    fun reduceNoise() = vm.launch {
        val (clip, input) = soundClip() ?: return@launch
        val model = modelFor(AiTask.SPEECH_ENHANCEMENT) ?: return@launch vm.showMessage("Import a noise reduction model in AI Studio first.")
        val dir = vm.recordingsDir() ?: return@launch
        val out = File(dir, "denoised-${stamp()}.wav")
        run(AiJob.Denoise(client.newId(), input, model.id, vm.settingsRepository.current().aiThreads, out.path)) ?: return@launch
        val wav = withContext(Dispatchers.IO) { wav(out) } ?: return@launch vm.showMessage("The cleaned sound could not be read back.")
        vm.session?.update { m -> m.copy(media = m.media + wav.item) }
        if (vm.edit { t, _ -> CleanedSoundEdits.add(t, clip.id, wav.item.id, wav.durationUs) }) {
            vm.showInfo("Noise reduced with ${model.name}. The original sound is unchanged; Undo brings it back.")
        }
    }

    /** Read aloud (AI-08): the selected text clip's words as speech on an audio track at the clip's start. */
    fun readAloud() = vm.launch {
        val m = vm.session?.manifest?.value ?: return@launch
        val textClip = vm.view.value.selection.mapNotNull { m.timeline.clip(it) }.firstOrNull { it.kind == ClipKind.TEXT || it.kind == ClipKind.SUBTITLE }
            ?: return@launch
        val words = textClip.text?.trim().orEmpty()
        if (words.isEmpty()) return@launch vm.showMessage("Type some text first.")
        val model = modelFor(AiTask.TEXT_TO_SPEECH) ?: return@launch vm.showMessage("Import a text-to-speech model in AI Studio first.")
        val dir = vm.recordingsDir() ?: return@launch
        val out = File(dir, "speech-${stamp()}.wav")
        run(AiJob.Speak(client.newId(), words, model.id, 0, 1f, vm.settingsRepository.current().aiThreads, out.path)) ?: return@launch
        val wav = withContext(Dispatchers.IO) { wav(out) } ?: return@launch vm.showMessage("The speech could not be read back.")
        val fm = vm.session?.frameMath ?: return@launch
        val p = RecordingEdits.place(fm, textClip.startUs, null, wav.frames, wav.rate)
            ?: return@launch vm.showMessage("The speech is shorter than a frame.")
        vm.session?.update { mm -> mm.copy(media = mm.media + wav.item) }
        val track = RecordingEdits.trackFor(m.timeline, textClip.startUs)
        if (vm.edit { t, _ -> RecordingEdits.add(t, wav.item.id, wav.durationUs, p, track) }) {
            vm.showInfo("Added the text read aloud by ${model.name}.")
        }
    }

    /**
     * Remove background (AI-05): the selected photo clip's subject, cut out by the default segmentation model into a
     * transparent PNG in the project's folder, replaces the photo in the clip (one undoable edit). The photo is kept.
     */
    /** The one video clip selected (with or without its linked sound), not a freeze frame or a cut-out already. */
    fun selectedVideo(): Clip? {
        val m = vm.session?.manifest?.value ?: return null
        val clip = vm.view.value.selection.mapNotNull { m.timeline.clip(it) }.filter { it.kind == ClipKind.VIDEO }.singleOrNull() ?: return null
        if (clip.frozen) return null
        return clip.takeIf { m.media.firstOrNull { it.id == clip.mediaId }?.metadata?.packedAlpha == null }
    }

    fun removeBackground() {
        if (selectedVideo() != null) return removeVideoBackground()
        removePhotoBackground()
    }

    /**
     * AI-06: the selected video clip's part of its source, every frame through the segmenter, into a packed-alpha video
     * that the clip then shows (same place, timing, speed and look; its linked sound stays the original's).
     */
    private fun removeVideoBackground() = vm.launch {
        val clip = selectedVideo() ?: return@launch
        val (added, cut, end) = cutOut(clip) ?: return@launch
        if (vm.edit { t, fm -> CutoutEdits.show(t, fm, clip.id, added.id, cut.firstFrameUs, added.metadata.durationUs ?: cut.durationUs, cut.frameUs) }) {
            vm.showInfo("${end.message ?: "Background removed."} The original video is unchanged and its sound keeps playing; Undo brings it back.")
        }
    }

    /** A finished video cut-out: the packed-alpha copy in the media library, its details, and the job's end. */
    internal data class Cutout(val media: MediaItem, val cut: VideoCutout, val end: AiJobState)

    /**
     * AI-06, FX-15: [clip]'s part of its source through the segmenter into a packed-alpha copy, added to the project's
     * media (the original is never changed). Null, with the reason shown, when it can't be made or was cancelled.
     */
    internal suspend fun cutOut(clip: Clip): Cutout? {
        val m = vm.session?.manifest?.value ?: return null
        val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return null
        if (item.id in vm.missing.value) return null.also { vm.showMessage("\"${item.displayName}\" is offline. Relink it first.") }
        val model = modelFor(AiTask.IMAGE_SEGMENTATION)
            ?: return null.also { vm.showMessage("Import a MediaPipe image segmentation model (for example selfie_segmenter.tflite) in AI Studio first.") }
        val dir = vm.recordingsDir() ?: return null
        val stamp = stamp()
        val out = File(dir, "cutout-$stamp.mp4")
        val result = File(dir, ".cutout-$stamp.json")
        val (from, until) = CutoutEdits.sourceRange(clip)
        val end = run(AiJob.RemoveVideoBackground(client.newId(), AiImageInput(item.uri, item.displayName), model.id, out.path, result.path, from, until))
        if (end == null) {
            result.delete()
            return null
        }
        val cut = readAndDelete(result) { AiWire.json.decodeFromString(VideoCutout.serializer(), it) }
        if (cut == null) {
            out.delete()
            return null.also { vm.showMessage("The cut-out's details could not be read; nothing was changed.") }
        }
        val session = vm.session ?: return null
        val added = library.addGenerated(session, out) { meta ->
            meta.copy(packedAlpha = cut.layout, width = cut.pictureWidth, height = cut.pictureHeight, rotationDegrees = cut.rotationDegrees)
        }.getOrElse { e ->
            out.delete()
            return null.also { vm.showMessage("The cut-out could not be added: ${e.message}") }
        }
        return Cutout(added, cut, end)
    }

    private fun removePhotoBackground() = vm.launch {
        val m = vm.session?.manifest?.value ?: return@launch
        val clip = vm.view.value.selection.singleOrNull()?.let { m.timeline.clip(it) }?.takeIf { it.kind == ClipKind.IMAGE } ?: return@launch
        val item = m.media.firstOrNull { it.id == clip.mediaId } ?: return@launch
        if (item.id in vm.missing.value) return@launch vm.showMessage("\"${item.displayName}\" is offline. Relink it first.")
        val model = modelFor(AiTask.IMAGE_SEGMENTATION) ?: return@launch vm.showMessage("Import a MediaPipe image segmentation model (for example selfie_segmenter.tflite) in AI Studio first.")
        val dir = vm.recordingsDir() ?: return@launch
        val out = File(dir, "cutout-${stamp()}.png")
        val end = run(AiJob.RemoveBackground(client.newId(), AiImageInput(item.uri, item.displayName), model.id, out.path)) ?: return@launch
        val session = vm.session ?: return@launch
        val added = library.addGenerated(session, out).getOrElse { e ->
            out.delete()
            return@launch vm.showMessage("The cut-out could not be added: ${e.message}")
        }
        if (vm.edit { t, fm -> ReplaceEdits.replace(t, fm, clip.id, MediaSource(added.id, MediaType.IMAGE, null, false)) }) {
            vm.showInfo("${end.message ?: "Background removed."} The original photo is unchanged; Undo brings it back.")
        }
    }

    internal fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())

    private class Wav(val item: MediaItem, val frames: Long, val rate: Int) {
        val durationUs: Long get() = RecordingEdits.fileDurationUs(frames, rate)
    }

    /** A media item for a WAV the AI engine wrote (mono 16-bit), or null if it can't be read. */
    private fun wav(f: File): Wav? = try {
        val (frames, rate) = WavInfo.read(f)
        Wav(VoiceoverActions.recordingItem(f, frames, rate), frames, rate)
    } catch (e: Exception) {
        VLog.w(TAG, "Reading ${f.name} failed", e)
        null
    }

    internal fun <T> readAndDelete(f: File, parse: (String) -> T): T? = try {
        parse(f.readText())
    } catch (e: Exception) {
        VLog.w(TAG, "Reading ${f.name} failed", e)
        null
    } finally {
        f.delete()
    }

    private companion object {
        const val TAG = "AiEdit"
    }
}

/** Reads the frame count and sample rate of a mono 16-bit PCM WAV this app wrote (44-byte header). */
internal object WavInfo {
    fun read(f: File): Pair<Long, Int> {
        val h = ByteArray(44)
        f.inputStream().use { if (it.read(h) != 44) throw java.io.IOException("Too short") }
        fun le32(o: Int) = (h[o].toLong() and 0xff) or ((h[o + 1].toLong() and 0xff) shl 8) or ((h[o + 2].toLong() and 0xff) shl 16) or ((h[o + 3].toLong() and 0xff) shl 24)
        if (String(h, 0, 4) != "RIFF" || String(h, 8, 4) != "WAVE") throw java.io.IOException("Not a WAV file")
        val rate = le32(24).toInt()
        val channels = (h[22].toInt() and 0xff)
        val frames = le32(40) / (2 * channels.coerceAtLeast(1))
        if (rate <= 0 || frames <= 0) throw java.io.IOException("Empty")
        return frames to rate
    }
}
