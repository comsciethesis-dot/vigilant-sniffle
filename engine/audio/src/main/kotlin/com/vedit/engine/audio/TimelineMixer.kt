package com.vedit.engine.audio

import android.content.ContentResolver
import android.net.Uri
import com.vedit.engine.audio.decode.AudioClipReader
import com.vedit.engine.audio.mix.ClipFailure
import com.vedit.engine.audio.mix.ClipSourceOpener
import com.vedit.engine.audio.mix.MixEngine
import com.vedit.engine.audio.mix.SincResampler
import com.vedit.engine.audio.mix.SpeedStage
import com.vedit.engine.audio.mix.StereoResampler

/**
 * The mixer (AUD-01), the one function that makes the timeline's sound, for preview (AudioTrack) and export
 * (AAC encoder) alike (CLAUDE.md "Audio"): [MixEngine] with clip sound decoded from the project's media
 * ([AudioClipReader]: MediaCodec, the windowed-sinc resampler, the standard downmix and the speed stage). Every
 * clip's channels, effects, volume, fades and keyframes, ducking, the master gain and the master limiter are applied
 * inside [MixEngine] (M4 Part B, DECISIONS.md). With [measure], the master gain and limiter are left out (loudness
 * measurement, AUD-10). Not thread-safe: one thread mixes.
 */
class TimelineMixer(
    resolver: ContentResolver,
    resamplerFor: (rate: Int, channels: Int) -> StereoResampler = ::SincResampler,
    measure: Boolean = false,
) : AutoCloseable {
    private val engine = MixEngine(opener(resolver, resamplerFor), measure)

    /**
     * Writes the mix of [snapshot] for the block of `frames` stereo frames starting at 48 kHz frame [firstSample]
     * into [mix] (overwriting). Media in [skip] is left out. Returns the clips that failed in this block; with none,
     * the block is complete. A block that doesn't follow the previous one is a seek: the mixer pre-rolls so it sounds
     * the same as if it had played from the start.
     */
    fun mix(snapshot: AudioSnapshot, firstSample: Long, frames: Int, mix: FloatArray, skip: Set<String> = emptySet()): List<ClipFailure> =
        engine.mix(snapshot.timeline, snapshot.media, snapshot.unavailable, snapshot.masterGainDb, firstSample, frames, mix, skip)

    override fun close() = engine.close()

    companion object {
        /** Clip sound decoded from the project's media: MediaCodec, the resampler and the speed stage. */
        fun opener(
            resolver: ContentResolver,
            resamplerFor: (rate: Int, channels: Int) -> StereoResampler = ::SincResampler,
        ): ClipSourceOpener = ClipSourceOpener { item, sourceUs, speedPercent, keepPitch ->
            AudioClipReader(resolver, Uri.parse(item.uri), sourceUs) { rate, channels ->
                SpeedStage.wrap(resamplerFor(rate, channels), speedPercent, keepPitch)
            }
        }
    }
}
