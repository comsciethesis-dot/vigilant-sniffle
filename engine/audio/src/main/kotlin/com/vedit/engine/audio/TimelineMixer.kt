package com.vedit.engine.audio

import android.content.ContentResolver
import android.net.Uri
import com.vedit.engine.audio.decode.AudioClipReader
import com.vedit.engine.audio.mix.AudioMixPlan
import com.vedit.engine.audio.mix.ClipSound
import com.vedit.engine.audio.mix.MixSegment
import com.vedit.engine.audio.mix.SincResampler
import com.vedit.engine.audio.mix.SpeedStage
import com.vedit.engine.audio.mix.StereoResampler
import java.io.IOException

/**
 * The mixer (AUD-01), the one function that makes the timeline's sound, for preview (AudioTrack) and export
 * (AAC encoder) alike (CLAUDE.md "Audio"; M4 Part A, DECISIONS.md): for each block of 48 kHz stereo float frames
 * it decodes every audible clip ([AudioMixPlan]: mute, solo, main-track mute), converts it to 48 kHz stereo with
 * the windowed-sinc resampler and the standard downmix, applies its channels, volume, volume keyframes and fades
 * ([ClipSound]), sums the clips and clips the sum to ±1. Readers stream from the clip's position and are kept
 * while the clip sounds. Not thread-safe: one thread mixes.
 */
class TimelineMixer(
    private val resolver: ContentResolver,
    private val resamplerFor: (rate: Int, channels: Int) -> StereoResampler = ::SincResampler,
) : AutoCloseable {
    private val readers = HashMap<String, AudioClipReader>()
    private var temp = FloatArray(0)
    private var clipBuffer = FloatArray(0)

    /** A clip's sound failed; the mixer has dropped its reader. */
    class ClipFailure(val mediaId: String, val displayName: String, val reason: String)

    /**
     * Sums every audible clip of [snapshot] into [mix] (`frames` stereo frames, zeroed by the caller) for
     * the block starting at 48 kHz frame [firstSample], then clips the block to ±1 ([ClipSound.clip]). Media in
     * [skip] is left out. Returns the clips that failed in this block; with none, the block is complete.
     */
    fun mix(snapshot: AudioSnapshot, firstSample: Long, frames: Int, mix: FloatArray, skip: Set<String> = emptySet()): List<ClipFailure> {
        if (temp.size < frames * 2) temp = FloatArray(frames * 2)
        if (clipBuffer.size < frames * 2) clipBuffer = FloatArray(frames * 2)
        val segments = AudioMixPlan.segments(snapshot.timeline, firstSample, frames, snapshot.unavailable + skip)
        val live = segments.map { readerKey(it) }.toSet()
        readers.keys.filter { it !in live }.forEach { readers.remove(it)?.close() }
        var failures: MutableList<ClipFailure>? = null
        for (seg in segments) {
            val item = snapshot.media[seg.mediaId] ?: continue
            try {
                // A speed change makes a new reader (the key includes it), started at the right source time.
                val reader = readers.getOrPut(readerKey(seg)) {
                    AudioClipReader(resolver, Uri.parse(item.uri), seg.sourceUs) { rate, channels ->
                        SpeedStage.wrap(resamplerFor(rate, channels), seg.speedPercent, seg.keepPitch)
                    }
                }
                java.util.Arrays.fill(clipBuffer, 0, seg.frames * 2, 0f)
                reader.mixInto(clipBuffer, 0, seg.frames, temp)
                val clip = seg.clip
                if (clip == null) {
                    for (i in 0 until seg.frames * 2) mix[seg.offset * 2 + i] += clipBuffer[i]
                } else {
                    ClipSound.addInto(mix, seg.offset, clipBuffer, seg.frames, clip, firstSample + seg.offset)
                }
            } catch (e: IOException) {
                readers.remove(readerKey(seg))?.close()
                (failures ?: mutableListOf<ClipFailure>().also { failures = it }) += ClipFailure(item.id, item.displayName, e.message ?: "It could not be decoded.")
            }
        }
        ClipSound.clip(mix, frames * 2)
        return failures ?: emptyList()
    }

    private fun readerKey(seg: MixSegment) = "${seg.clipId}@${seg.speedPercent}${if (seg.keepPitch) "k" else "v"}"

    override fun close() {
        readers.values.forEach { it.close() }
        readers.clear()
    }
}
