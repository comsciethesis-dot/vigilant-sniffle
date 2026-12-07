package com.vedit.engine.audio

import android.content.ContentResolver
import android.net.Uri
import com.vedit.engine.audio.decode.AudioClipReader
import com.vedit.engine.audio.mix.AudioMixPlan
import com.vedit.engine.audio.mix.Resampler
import com.vedit.engine.audio.mix.StereoResampler
import java.io.IOException

/**
 * The mixer (AUD-01), shared by preview and export (CLAUDE.md "Audio"): for each block of 48 kHz stereo
 * float frames it decodes every audible clip ([AudioMixPlan]) and sums them. Readers stream from the
 * clip's position and are kept while the clip sounds. The preview hands it a linear resampler; export a
 * windowed sinc. Not thread-safe: one thread mixes.
 */
class TimelineMixer(
    private val resolver: ContentResolver,
    private val resamplerFor: (rate: Int, channels: Int) -> StereoResampler = ::Resampler,
) : AutoCloseable {
    private val readers = HashMap<String, AudioClipReader>()
    private var temp = FloatArray(0)

    /** A clip's sound failed; the mixer has dropped its reader. */
    class ClipFailure(val mediaId: String, val displayName: String, val reason: String)

    /**
     * Sums every audible clip of [snapshot] into [mix] (`frames` stereo frames, zeroed by the caller) for
     * the block starting at 48 kHz frame [firstSample]. Media in [skip] is left out. Returns the clips
     * that failed in this block; with none, the block is complete. Samples are not clipped here.
     */
    fun mix(snapshot: AudioSnapshot, firstSample: Long, frames: Int, mix: FloatArray, skip: Set<String> = emptySet()): List<ClipFailure> {
        if (temp.size < frames * 2) temp = FloatArray(frames * 2)
        val segments = AudioMixPlan.segments(snapshot.timeline, firstSample, frames, snapshot.unavailable + skip)
        val live = segments.map { it.clipId }.toSet()
        readers.keys.filter { it !in live }.forEach { readers.remove(it)?.close() }
        var failures: MutableList<ClipFailure>? = null
        for (seg in segments) {
            val item = snapshot.media[seg.mediaId] ?: continue
            try {
                val reader = readers.getOrPut(seg.clipId) { AudioClipReader(resolver, Uri.parse(item.uri), seg.sourceUs, resamplerFor) }
                reader.mixInto(mix, seg.offset, seg.frames, temp)
            } catch (e: IOException) {
                readers.remove(seg.clipId)?.close()
                (failures ?: mutableListOf<ClipFailure>().also { failures = it }) += ClipFailure(item.id, item.displayName, e.message ?: "It could not be decoded.")
            }
        }
        return failures ?: emptyList()
    }

    override fun close() {
        readers.values.forEach { it.close() }
        readers.clear()
    }
}
