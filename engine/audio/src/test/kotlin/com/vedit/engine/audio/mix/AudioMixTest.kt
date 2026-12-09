package com.vedit.engine.audio.mix

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackEdits
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** AUD-01, AUD-02, TL-04: what is mixed, sample-exact, and the conversion to 48 kHz stereo float. */
class AudioMixTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    /** A 4 s video with sound at 0 s (its sound on "Audio 1") and a 10 s song at 1 s on "Audio 2". */
    private fun timeline(): Timeline {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource("v", MediaType.VIDEO, 4_000_000, true), 0).ok()
        t = ClipPlacement.addMedia(t, fm, MediaSource("s", MediaType.AUDIO, 10_000_000, true), 1_000_000).ok()
        return t
    }

    @Test fun sampleTimeConversionIsExact() {
        assertEquals(48_000L, AudioTime.sampleAt(1_000_000))
        assertEquals(1_000_000L, AudioTime.timeOf(48_000))
        assertEquals(2L, AudioTime.sampleAt(21)) // 21 µs = 1.008 samples: the next whole sample
        assertEquals(1_600L, AudioTime.sampleAt(33_333)) // a 30 fps frame boundary, 1599.98 samples
    }

    @Test fun videoSoundAndMusicAreMixedAndMutedTracksAreSilent() {
        val t = timeline()
        assertEquals(listOf("Audio 1", "Audio 2"), t.tracksOf(TrackKind.AUDIO).map { it.name })
        // A block from 0.99 s to about 1.01 s: the video's sound throughout, the song from exactly 1 s.
        val first = AudioTime.sampleAt(990_000)
        val segs = AudioMixPlan.segments(t, first, 1024)
        val sound = segs.single { it.mediaId == "v" }
        assertEquals(0, sound.offset)
        assertEquals(1024, sound.frames)
        assertEquals(990_000L, sound.sourceUs)
        val song = segs.single { it.mediaId == "s" }
        assertEquals((48_000 - first).toInt(), song.offset)
        assertEquals(1024 - song.offset, song.frames)
        assertEquals(0L, song.sourceUs)
        assertTrue(song.clipStartsInBlock)

        // Mute "Audio 2": only the video's sound is left.
        val muted = TrackEdits.setMuted(t, t.tracksOf(TrackKind.AUDIO)[1].id, true).ok()
        assertEquals(listOf("v"), AudioMixPlan.segments(muted, first, 1024).map { it.mediaId })
        assertTrue(AudioMixPlan.hasAudibleAudio(muted))
        val allMuted = TrackEdits.setMuted(muted, muted.tracksOf(TrackKind.AUDIO)[0].id, true).ok()
        assertTrue(AudioMixPlan.segments(allMuted, first, 1024).isEmpty())
        assertFalse(AudioMixPlan.hasAudibleAudio(allMuted))
        // Unplayable media is left out (its reason is shown elsewhere).
        assertEquals(listOf("s"), AudioMixPlan.segments(t, first, 1024, unavailable = setOf("v")).map { it.mediaId })
    }

    @Test fun aClipEndsOnItsLastSample() {
        val t = timeline()
        val end = AudioTime.sampleAt(4_000_000) // the video's sound ends at 4 s
        val segs = AudioMixPlan.segments(t, end - 100, 1024).single { it.mediaId == "v" }
        assertEquals(0, segs.offset)
        assertEquals(100, segs.frames)
        assertTrue(AudioMixPlan.segments(t, end, 1024).none { it.mediaId == "v" })
    }

    @Test fun pcmEncodingsBecomeFloats() {
        val b16 = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(Short.MIN_VALUE).putShort(16384).flip() as ByteBuffer
        val out = FloatArray(4)
        assertEquals(2, Pcm.toFloat(b16, Pcm.ENCODING_PCM_16BIT, out))
        assertEquals(-1f, out[0], 0f)
        assertEquals(0.5f, out[1], 0f)
        val bf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.25f).flip() as ByteBuffer
        assertEquals(1, Pcm.toFloat(bf, Pcm.ENCODING_PCM_FLOAT, out))
        assertEquals(0.25f, out[0], 0f)
        val b24 = ByteBuffer.wrap(byteArrayOf(0, 0, 0x40)) // 0x400000 = half scale
        assertEquals(1, Pcm.toFloat(b24, Pcm.ENCODING_PCM_24BIT_PACKED, out))
        assertEquals(0.5f, out[0], 0f)
    }

    @Test fun at48kStereoTheResamplerIsExact() {
        val r = Resampler(48_000, 2)
        val input = FloatArray(200) { it / 200f }
        r.push(input, 100)
        val out = FloatArray(200)
        assertEquals(100, r.pull(out, 0, 100))
        assertTrue(input.contentEquals(out))
    }

    @Test fun monoIsCopiedToBothSidesAndSurroundIsFolded() {
        val mono = Resampler(48_000, 1)
        mono.push(floatArrayOf(0.5f, -0.5f), 2)
        val out = FloatArray(4)
        assertEquals(2, mono.pull(out, 0, 2))
        assertTrue(floatArrayOf(0.5f, 0.5f, -0.5f, -0.5f).contentEquals(out))
        val six = Resampler(48_000, 6)
        six.push(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f), 1)
        val o2 = FloatArray(2)
        assertEquals(1, six.pull(o2, 0, 1))
        // M4: the standard downmix keeps a front-left signal at its level.
        assertTrue(o2[0] == 1f && o2[1] == 0f)
    }

    @Test fun fortyFourPointOneKhzBecomesFortyEightWithTheSamePitchAndLength() {
        val r = Resampler(44_100, 2)
        val seconds = 2
        val inFrames = 44_100 * seconds
        val input = FloatArray(inFrames * 2) { i -> sin(2 * PI * 1000 * (i / 2) / 44_100.0).toFloat() }
        val out = FloatArray(48_000 * seconds * 2 + 100)
        var produced = 0
        // Push in uneven chunks, as a decoder would.
        var at = 0
        while (at < inFrames) {
            val n = minOf(1_337, inFrames - at)
            r.push(input.copyOfRange(at * 2, (at + n) * 2), n)
            produced += r.pull(out, produced, out.size / 2 - produced)
            at += n
        }
        assertTrue("produced $produced", abs(produced - 48_000 * seconds) <= 2)
        // Still a 1 kHz tone: compare with the ideal at 48 kHz.
        var maxErr = 0f
        for (i in 0 until produced - 1) {
            val ideal = sin(2 * PI * 1000 * i / 48_000.0).toFloat()
            maxErr = maxOf(maxErr, abs(out[i * 2] - ideal))
        }
        assertTrue("max error $maxErr", maxErr < 0.02f)
    }
}
