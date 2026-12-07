package com.vedit.engine.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.net.Uri
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.audio.clock.AudioMasterClock
import com.vedit.engine.audio.clock.AudioPosition
import com.vedit.engine.audio.decode.AudioClipReader
import com.vedit.engine.audio.mix.AudioMixPlan
import com.vedit.engine.audio.mix.AudioTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/** The sound of one moment of the project: the timeline, its media, and media that can't be decoded. */
data class AudioSnapshot(val timeline: Timeline, val media: Map<String, MediaItem>, val unavailable: Set<String>)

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
        private val readers = HashMap<String, AudioClipReader>()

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
            val temp = FloatArray(BLOCK * 2)
            val stamp = AudioTimestamp()
            var sample = firstSample
            var started = false
            try {
                while (running) {
                    mix.fill(0f)
                    mixBlock(sample, mix, temp)
                    var written = 0
                    while (written < mix.size && running) {
                        val n = track.write(mix, written, mix.size - written, AudioTrack.WRITE_BLOCKING)
                        if (n < 0) throw IOException("AudioTrack write failed ($n)")
                        written += n
                    }
                    if (!started) { track.play(); started = true }
                    sample += BLOCK
                    if (track.getTimestamp(stamp)) clock.onPosition(AudioPosition(stamp.framePosition, stamp.nanoTime))
                }
            } catch (e: Exception) {
                if (running) VLog.e(TAG, "Audio playback stopped", e)
            } finally {
                runCatching { track.pause(); track.flush() }
                track.release()
                readers.values.forEach { it.close() }
                readers.clear()
            }
        }

        /** Sums every audible clip into [mix] for the block starting at [sample]. */
        private fun mixBlock(sample: Long, mix: FloatArray, temp: FloatArray) {
            val snap = snapshot
            val failed = _problems.value.keys
            val segments = AudioMixPlan.segments(snap.timeline, sample, BLOCK, snap.unavailable + failed)
            val live = segments.map { it.clipId }.toSet()
            readers.keys.filter { it !in live }.forEach { readers.remove(it)?.close() }
            for (seg in segments) {
                val item = snap.media[seg.mediaId] ?: continue
                try {
                    val reader = readers.getOrPut(seg.clipId) { AudioClipReader(resolver, Uri.parse(item.uri), seg.sourceUs) }
                    reader.mixInto(mix, seg.offset, seg.frames, temp)
                } catch (e: IOException) {
                    readers.remove(seg.clipId)?.close()
                    _problems.value = _problems.value + (item.id to "The sound of \"${item.displayName}\" can't be played: ${e.message}")
                    VLog.w(TAG, "Sound of ${item.displayName} failed: ${e.message}")
                }
            }
            for (i in mix.indices) mix[i] = mix[i].coerceIn(-1f, 1f)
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
