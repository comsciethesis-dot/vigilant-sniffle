package com.vedit.engine.audio.mix

import com.vedit.core.model.MediaItem
import com.vedit.core.model.timeline.Timeline
import com.vedit.engine.audio.dsp.LoudnessMeter
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Loudness measurement (AUD-10) through the same mixer as preview and export ([MixEngine] in measure mode: every
 * effect, volume and ducking, but no master gain and no limiter), by ITU-R BS.1770 ([LoudnessMeter]).
 */
object LoudnessScan {
    /**
     * Integrated loudness in LUFS of [t]'s mix from frame [fromFrame] to [toFrame]; −∞ if it is silent. Throws
     * [IOException] with the reason if a clip's sound can't be decoded. [progress] gets 0..1; [cancelled] stops it.
     */
    fun measure(
        opener: ClipSourceOpener,
        t: Timeline,
        media: Map<String, MediaItem>,
        unavailable: Set<String>,
        fromFrame: Long,
        toFrame: Long,
        progress: (Double) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): Double {
        val meter = LoudnessMeter()
        val buf = FloatArray(BLOCK * 2)
        MixEngine(opener, measure = true).use { engine ->
            var at = fromFrame
            var blocks = 0
            while (at < toFrame) {
                if (cancelled()) throw CancellationException("Measuring was cancelled.")
                val n = minOf(BLOCK.toLong(), toFrame - at).toInt()
                val failures = engine.mix(t, media, unavailable, 0.0, at, n, buf)
                failures.firstOrNull()?.let { throw IOException("The sound of \"${it.displayName}\" can't be played: ${it.reason}") }
                meter.add(buf, 0, n)
                at += n
                if (++blocks % 50 == 0) progress((at - fromFrame).toDouble() / (toFrame - fromFrame))
            }
        }
        progress(1.0)
        return meter.integrated()
    }

    /**
     * Loudness of the clip [clipId] alone as it sounds (its volume, fades, keyframes, channels and effects), heard
     * whatever its track's mute and solo, for Normalize. −∞ if it is silent; null if it no longer exists.
     */
    fun clip(opener: ClipSourceOpener, t: Timeline, media: Map<String, MediaItem>, clipId: String, cancelled: () -> Boolean = { false }): Double? {
        val track = t.trackOf(clipId) ?: return null
        val clip = t.clip(clipId) ?: return null
        val alone = Timeline(tracks = listOf(track.copy(clips = listOf(clip), muted = false, solo = false, locked = false)))
        return measure(opener, alone, media, emptySet(), AudioTime.sampleAt(clip.startUs), AudioTime.sampleAt(clip.endUs), cancelled = cancelled)
    }

    private const val BLOCK = 4_096
}
