package com.vedit.engine.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.audio.clock.AudioMasterClock
import com.vedit.engine.audio.clock.AudioPosition
import com.vedit.engine.audio.mix.AudioTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/**
 * The sound of one moment of the project: the timeline, its media, media that can't be decoded, and the master gain
 * (export loudness once measured, AUD-10; 0 dB otherwise).
 */
data class AudioSnapshot(
    val timeline: Timeline,
    val media: Map<String, MediaItem>,
    val unavailable: Set<String>,
    val masterGainDb: Double = 0.0,
)

/**
 * Preview playback of the timeline's sound (AUD-01, AUD-02, PRV-02): a mixer thread decodes every
 * audible clip ([AudioMixPlan]) to 48 kHz stereo float, sums them and writes the mix to a float
 * AudioTrack. What the AudioTrack reports as played drives the [AudioMasterClock], which the video
 * follows. Muted tracks are not decoded at all.
 */
class AudioPlayer(context: Context) {
    private val resolver = context.applicationContext.contentResolver
    @Volatile private var session: Session? = null
    private val _problems = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Sound that could not be played during this playback, by media id, with the reason. */
    val problems: StateFlow<Map<String, String>> = _problems.asStateFlow()

    /**
     * Starts playing the timeline's sound from [fromUs] and returns the clock to follow. The snapshot can
     * be replaced while playing with [update] (for example when a track is muted).
     */
    fun start(snapshot: AudioSnapshot, fromUs: Long): AudioMasterClock {
        stop()
        _problems.value = emptyMap()
        val firstSample = AudioTime.sampleAt(fromUs)
        val clock = AudioMasterClock(AudioTime.timeOf(firstSample))
        val s = Session(snapshot, firstSample, clock)
        session = s
        s.thread.start()
        return clock
    }

    fun update(snapshot: AudioSnapshot) { session?.snapshot = snapshot }

    /**
     * Whether the timeline's sound is heard (AUD-07). Off while recording a voiceover without earphones, to avoid
     * echo: the mix still runs and the AudioTrack still plays (silence), so the clock and the timing stay the same.
     */
    @Volatile var monitor: Boolean = true

    /** Stops playback and frees the AudioTrack and every decoder. Returns once the mixer thread has ended. */
    fun stop() {
        val s = session ?: return
        session = null
        s.running = false
        s.thread.interrupt()
        s.thread.join(2_000)
    }

    private inner class Session(@Volatile var snapshot: AudioSnapshot, private val firstSample: Long, private val clock: AudioMasterClock) {
        @Volatile var running = true
        val thread = Thread({ run() }, "VeditAudioMix").apply { priority = Thread.MAX_PRIORITY }
        private val mixer = TimelineMixer(resolver)

        private fun run() {
            val minBytes = AudioTrack.getMinBufferSize(AudioTime.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(AudioTime.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                    .setBufferSizeInBytes(maxOf(minBytes * 2, BLOCK * 8 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) {
                VLog.e(TAG, "AudioTrack could not be created", e)
                _problems.value = mapOf(OUTPUT_KEY to "The sound output could not be opened: ${e.message}")
                return
            }
            val mix = FloatArray(BLOCK * 2)
            val stamp = AudioTimestamp()
            var sample = firstSample
            var started = false
            var lastUnderruns = 0
            try {
                while (running) {
                    mix.fill(0f)
                    mixBlock(sample, mix)
                    var written = 0
                    while (written < mix.size && running) {
                        val n = track.write(mix, written, mix.size - written, AudioTrack.WRITE_BLOCKING)
                        if (n < 0) throw IOException("AudioTrack write failed ($n)")
                        written += n
                    }
                    if (!started) { track.play(); started = true }
                    sample += BLOCK
                    if (track.getTimestamp(stamp)) clock.onPosition(AudioPosition(stamp.framePosition, stamp.nanoTime))
                    // Preview performance (M4 Part A): every underrun the sound output reports is logged.
                    val underruns = track.underrunCount
                    if (underruns > lastUnderruns) {
                        VLog.w(TAG, "Audio underrun: ${underruns - lastUnderruns} more (total $underruns) at sample $sample, ${snapshot.timeline.tracks.count { it.kind == com.vedit.core.model.timeline.TrackKind.AUDIO }} audio tracks")
                        lastUnderruns = underruns
                    }
                }
            } catch (e: Exception) {
                if (running) VLog.e(TAG, "Audio playback stopped", e)
            } finally {
                runCatching { track.pause(); track.flush() }
                track.release()
                mixer.close()
            }
        }

        /** The shared mixer's block starting at [sample] (limited to −1 dBFS), then the monitor gain. */
        private fun mixBlock(sample: Long, mix: FloatArray) {
            for (f in mixer.mix(snapshot, sample, BLOCK, mix, _problems.value.keys)) {
                _problems.value = _problems.value + (f.mediaId to "The sound of \"${f.displayName}\" can't be played: ${f.reason}")
                VLog.w(TAG, "Sound of ${f.displayName} failed: ${f.reason}")
            }
            // While recording a voiceover the picture plays muted (AUD-07), but the AudioTrack keeps running as the clock.
            if (!monitor) java.util.Arrays.fill(mix, 0f)
        }
    }

    companion object {
        /** Key in [problems] when the sound output itself failed; the caller then plays without sound. */
        const val OUTPUT_KEY = ""
        private const val TAG = "AudioPlayer"
        /** About 21 ms per mix block. */
        private const val BLOCK = 1024
    }
}
