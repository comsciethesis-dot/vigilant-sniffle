package com.vedit.feature.editor

import android.net.Uri
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.RecordingEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.audio.record.AndroidMic
import com.vedit.engine.audio.record.MicInput
import com.vedit.engine.audio.record.Take
import com.vedit.engine.audio.record.VoiceoverJobs
import com.vedit.engine.audio.record.VoiceoverRecorder
import com.vedit.engine.audio.record.WavWriter
import com.vedit.core.project.Recordings
import com.vedit.engine.media.Fingerprinter
import com.vedit.engine.media.timeline.Waveform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** A take being recorded, as the timeline shows it growing (AUD-07). */
data class LiveTake(
    /** The playhead where recording started. */
    val fromUs: Long,
    /** The audio track it grows on; null for a new track. */
    val trackId: String?,
    val frames: Long,
    val sampleRate: Int,
    /** Where it would land if stopped now; null while shorter than a frame. */
    val placement: RecordingEdits.Placement?,
    val peaks: ByteArray,
) {
    /** The timeline with the take on it, exactly as stopping now would add it; [t] itself while shorter than a frame. */
    fun shownOn(t: Timeline): Timeline {
        val p = placement ?: return t
        return (RecordingEdits.add(t, LIVE_MEDIA_ID, RecordingEdits.fileDurationUs(frames, sampleRate), p, trackId) as? EditResult.Applied)?.timeline ?: t
    }

    /** Peaks so far, laid out from the file's start like a finished waveform. */
    val waveform: Waveform get() = Waveform(VoiceoverRecorder.BUCKETS_PER_SECOND, peaks)

    companion object {
        /** The media id of the take on the live timeline. */
        const val LIVE_MEDIA_ID = "live-voiceover"
    }
}

/**
 * Voiceover (AUD-07), CapCut-style: Audio › Record opens a panel with a big round button. Recording starts at the
 * playhead; the video plays along, muted unless the owner turns on Hear video (for earphones); the take grows on the
 * timeline; on stop it lands, as one undoable edit, where the voice lines up with the picture (the microphone's input
 * delay taken out, [RecordingEdits.place]). The take is a lossless WAV in the project's recordings folder, so it is
 * part of the project's `.vedit` files. A microphone foreground service keeps it going with the screen off.
 */
class VoiceoverActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val manifest get() = vm.session?.manifest?.value

    /** Makes the microphone; replaced in tests by a fake. */
    var micFactory: () -> MicInput = { AndroidMic(vm.context) }
    /** Starts and ends the microphone foreground service; replaced in tests. */
    var service: Pair<() -> Unit, () -> Unit> = { VoiceoverJobs.start(vm.context) } to { VoiceoverJobs.end(vm.context) }
    /** Plays the video while recording; replaced in JVM tests, where real playback never lets the UI go idle. */
    var playVideo: () -> Unit = { vm.play() }

    /** The Record panel is open in place of the toolbar. */
    val panelOpen = MutableStateFlow(false)
    /** The take being recorded, refreshed about 20 times a second; null when not recording. */
    val live = MutableStateFlow<LiveTake?>(null)
    /** Hear the timeline while recording (earphones); off by default, so the speaker doesn't leak into the microphone. */
    val hearVideo = MutableStateFlow(false)
    /** The clip of the last take, for Re-record; null when there is none. */
    val lastTake = MutableStateFlow<String?>(null)

    private var recorder: VoiceoverRecorder? = null
    private var fromUs = 0L
    private var trackId: String? = null
    private var ticker: Job? = null

    val recording: Boolean get() = recorder != null

    fun openPanel() {
        vm.pause()
        vm.actions.clearSelection()
        panelOpen.value = true
    }

    fun closePanel() {
        if (recording) stop()
        panelOpen.value = false
    }

    fun setHearVideo(on: Boolean) {
        hearVideo.value = on
        if (recording) vm.playback.monitor = on
    }

    /** The big button: starts recording at the playhead. The microphone permission is checked by the panel first. */
    fun start() {
        if (recording) return
        val session = vm.session ?: return
        val dir = vm.recordingsDir() ?: return
        vm.pause()
        val fm = session.frameMath
        val t = session.manifest.value.timeline
        fromUs = fm.timeOf(fm.frameOf(view.playheadUs))
        trackId = RecordingEdits.trackFor(t, fromUs)
        // Plain characters only, so the file's URI is its path (Recordings.relocate).
        val file = File(dir, "voiceover-${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())}.wav")
        val r = VoiceoverRecorder(micFactory(), file, vm.playback::timelineAt) { reason -> vm.launch { finish(reason) } }
        try {
            r.start()
        } catch (e: Exception) {
            VLog.w(TAG, "Recording could not start", e)
            return vm.showMessage(e.message ?: "The microphone could not be started.")
        }
        recorder = r
        service.first()
        VoiceoverJobs.onStopRequested = { vm.launch { stop() } }
        vm.playback.monitor = hearVideo.value
        playVideo()
        ticker = vm.launchJob {
            while (recorder === r) {
                val frames = r.frames
                val take = LiveTake(fromUs, trackId, frames, r.sampleRate, RecordingEdits.place(fm, fromUs, r.firstSampleUs, frames, r.sampleRate), r.peaks())
                live.value = take
                // Past the end of the video the playback stops; the playhead then follows the voice.
                if (!vm.playing.value) take.placement?.let { vm.setPlayhead(it.endUs) }
                delay(TICK_MS)
            }
        }
        VLog.i(TAG, "Recording started at $fromUs us into ${file.name}")
    }

    /** The big button again, or the notification's Stop: the take lands on the timeline. */
    fun stop() { vm.launch { finish(null) } }

    /** Re-record: the last take is removed (one undo step) and recording starts again where it started. */
    fun reRecord() {
        val id = lastTake.value ?: return
        val clip = manifest?.timeline?.clip(id)
        if (clip != null) {
            vm.edit { t, _ -> ClipEdits.delete(t, setOf(id)) }
            vm.setPlayhead(clip.startUs)
            vm.settlePlayhead()
        }
        lastTake.value = null
        start()
    }

    /** Stops the recorder and adds the take. [interruption] is why it stopped early, if it did. */
    private suspend fun finish(interruption: String?) {
        val r = recorder ?: return
        recorder = null
        ticker?.cancel()
        val take = withContext(Dispatchers.IO) { r.stop() }
        live.value = null
        vm.pause()
        vm.settlePlayhead()
        vm.playback.monitor = true
        service.second()
        commit(take, interruption ?: take.interruption)
    }

    /** The editor is closing while recording: stop and keep the take now, on this thread. */
    internal fun finishNow() {
        val r = recorder ?: return
        recorder = null
        ticker?.cancel()
        val take = r.stop()
        live.value = null
        vm.playback.monitor = true
        service.second()
        val item = itemFor(take) ?: return
        vm.session?.update { m -> m.copy(media = m.media + item) }
        place(take, item)
    }

    private suspend fun commit(take: Take, interruption: String?) {
        val item = withContext(Dispatchers.IO) { itemFor(take) }
        if (item == null) {
            take.file.delete()
            return vm.showMessage(interruption ?: "The recording was too short to keep. Hold the button a little longer.")
        }
        vm.session?.update { m -> m.copy(media = m.media + item) }
        val placed = place(take, item)
        if (interruption != null) vm.showMessage(interruption)
        else if (placed) vm.showInfo("Voiceover added (${"%.1f".format(Locale.ROOT, take.frames.toDouble() / take.sampleRate)} s). Play it, trim it, or tap Re-record.")
    }

    /** Adds the take's clip as one undoable edit and selects it; true if it was added. */
    private fun place(take: Take, item: MediaItem): Boolean {
        val fm = vm.session?.frameMath ?: return false
        val p = RecordingEdits.place(fm, fromUs, take.firstSampleUs, take.frames, take.sampleRate) ?: return false
        val before = manifest?.timeline?.allClips()?.map { it.second.id }?.toSet().orEmpty()
        val ok = vm.edit { t, _ -> RecordingEdits.add(t, item.id, RecordingEdits.fileDurationUs(take.frames, take.sampleRate), p, trackId) }
        if (ok) lastTake.value = manifest?.timeline?.allClips()?.map { it.second.id }?.firstOrNull { it !in before }
        if (take.firstSampleUs == null) VLog.w(TAG, "No input timestamp: the take was placed at the playhead without delay compensation")
        return ok
    }

    /** The media item of a take: we wrote the file, so its format is known; null when it is shorter than a frame. */
    private fun itemFor(take: Take): MediaItem? {
        val fm = vm.session?.frameMath ?: return null
        if (RecordingEdits.place(fm, fromUs, take.firstSampleUs, take.frames, take.sampleRate) == null) return null
        return recordingItem(take.file, take.frames, take.sampleRate)
    }

    /**
     * Takes in the recordings folder that no media item uses were cut off by a crash or force-stop while recording:
     * their WAV headers are repaired and they are added to the project's media, with a message, so nothing is lost.
     */
    internal suspend fun recoverLeftovers() {
        if (recording) return
        val session = vm.session ?: return
        val dir = vm.recordingsDir() ?: return
        val used = session.manifest.value.media.map { Recordings.fileName(it.uri) }.toSet()
        val items = withContext(Dispatchers.IO) {
            dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".wav") && it.name !in used }.mapNotNull { f ->
                val frames = WavWriter.repair(f)
                if (frames <= 0) null else recordingItem(f, frames, SAMPLE_RATE)
            }
        }
        if (items.isEmpty()) return
        session.update { m -> m.copy(media = m.media + items) }
        vm.showInfo("Recovered ${items.size} voiceover recording(s) that were cut off. They are in this project's media (Add audio).")
    }

    companion object {
        private const val TAG = "Voiceover"
        private const val SAMPLE_RATE = 48_000
        private const val TICK_MS = 50L

        /** A media item for a mono 16-bit WAV this app recorded. */
        fun recordingItem(file: File, frames: Long, sampleRate: Int): MediaItem {
            val durationUs = RecordingEdits.fileDurationUs(frames, sampleRate)
            val size = file.length()
            val fingerprint: Fingerprint = RandomAccessFile(file, "r").use { raf ->
                Fingerprinter.fingerprint({ offset, buffer, length -> raf.seek(offset); raf.read(buffer, 0, length) }, size, durationUs)
            }
            return MediaItem(
                id = UUID.randomUUID().toString(),
                uri = Uri.fromFile(file).toString(),
                displayName = file.name,
                type = MediaType.AUDIO,
                metadata = MediaMetadata(
                    container = "WAV", mimeType = "audio/wav", audioCodec = "PCM 16-bit", durationUs = durationUs,
                    audioSampleRate = sampleRate, audioChannels = 1, bitrate = sampleRate * 16, sizeBytes = size,
                ),
                fingerprint = fingerprint,
                importedAtMs = System.currentTimeMillis(),
            )
        }
    }
}
