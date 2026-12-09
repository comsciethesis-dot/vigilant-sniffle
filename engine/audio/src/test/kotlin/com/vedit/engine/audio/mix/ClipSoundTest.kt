package com.vedit.engine.audio.mix

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaType
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/** AUD-03, AUD-04, AUD-06, TL-05: gain, fades, keyframes, channels, downmix, solo and mute in the shared mixer. */
class ClipSoundTest {
    private val fm = FrameMath(FrameRate.FPS_30)
    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    /** Runs [clip] over [frames] samples of a constant (0.5, 0.25) stereo signal from timeline sample [first]. */
    private fun render(clip: Clip, first: Long, frames: Int, l: Float = 0.5f, r: Float = 0.25f): FloatArray {
        val src = FloatArray(frames * 2) { if (it % 2 == 0) l else r }
        val mix = FloatArray(frames * 2)
        ClipSound.addInto(mix, 0, src, frames, clip, first)
        return mix
    }

    private val clip = Clip("c", "m", ClipKind.AUDIO, 0, 4_000_000, 0, 10_000_000)

    @Test fun fiftyPercentIsHalfTheAmplitudeAndZeroIsExactSilence() {
        val half = render(clip.copy(volume = 0.5), 48_000, 480)
        assertTrue(half.indices.all { half[it] == (if (it % 2 == 0) 0.25f else 0.125f) })
        assertEquals(-6.02, 20 * log10(half[0] / 0.5), 0.01)
        val silent = render(clip.copy(volume = 0.0), 48_000, 480)
        assertTrue(silent.all { it == 0f && 1 / it > 0 || it == 0f })
        // A 0% clip without keyframes isn't even decoded.
        val t = AudioEdits.setVolume(timeline(), fm, listOf(song(timeline()).id), 0, 0.0).ok()
        assertTrue(AudioMixPlan.segments(t, 48_000, 1024).none { it.mediaId == "s" })
    }

    @Test fun fadeInGainAtStartMidpointAndEnd() {
        val c = clip.copy(fadeInUs = 1_000_000)
        val out = render(c, 0, 48_001, l = 1f, r = 1f)
        assertEquals(0f, out[0], 0f)
        assertEquals(0.25f, out[24_000 * 2], 1e-4f)
        assertEquals(1f, out[48_000 * 2], 0f)
        // Never steps down while rising.
        for (i in 1..48_000) assertTrue(out[i * 2] >= out[(i - 1) * 2] - 1e-7f)
    }

    @Test fun aVolumeRampFrom100To0PercentIsSilentFromTheSecondKeyframeOn() {
        val c = clip.copy(keyframes = listOf(Keyframe(0, KeyValues(volume = 1.0)), Keyframe(1_000_000, KeyValues(volume = 0.0))))
        val out = render(c, 0, 96_000, l = 1f, r = 1f)
        assertEquals(1f, out[0], 0f)
        assertEquals(AudioGain.lerpDb(1.0, 0.0, 0.5).toFloat(), out[24_000 * 2], 1e-5f)
        for (i in 48_000 until 96_000) assertEquals("sample $i", 0f, out[i * 2], 0f)
    }

    @Test fun channelModes() {
        fun first(mode: ChannelMode) = render(clip.copy(channels = mode), 0, 64).let { it[0] to it[1] }
        assertEquals(0.5f to 0.25f, first(ChannelMode.STEREO))
        assertEquals(0.375f to 0.375f, first(ChannelMode.MONO))
        assertEquals(0.5f to 0.5f, first(ChannelMode.LEFT))
        assertEquals(0.25f to 0.25f, first(ChannelMode.RIGHT))
    }

    @Test fun monoSourcesAreEqualLeftAndRight() {
        val r = SincResampler(48_000, 1)
        r.push(floatArrayOf(0.3f, -0.6f, 0.9f), 3)
        val out = FloatArray(6)
        assertEquals(3, r.pull(out, 0, 3))
        for (i in 0 until 3) assertEquals(out[i * 2], out[i * 2 + 1], 0f)
        assertEquals(0.3f, out[0], 0f)
    }

    @Test fun fivePointOneDownmixAt44kKeepsLevelAndLength() {
        // 2 s of 5.1 at 44.1 kHz: a 1 kHz tone at 0.5 in front left only, a 500 Hz tone at 0.5 in the centre only, noise in LFE.
        val seconds = 2
        val inFrames = 44_100 * seconds
        val ch = 6
        val input = FloatArray(inFrames * ch)
        val rnd = java.util.Random(1)
        for (i in 0 until inFrames) {
            input[i * ch] = (0.5 * sin(2 * PI * 1000 * i / 44_100.0)).toFloat()
            input[i * ch + 2] = (0.5 * sin(2 * PI * 500 * i / 44_100.0)).toFloat()
            input[i * ch + 3] = rnd.nextFloat() - 0.5f
        }
        val r = SincResampler(44_100, ch)
        val out = FloatArray((48_000 * seconds + 200) * 2)
        var produced = 0
        var at = 0
        while (at < inFrames) {
            val n = minOf(1_111, inFrames - at)
            r.push(input.copyOfRange(at * ch, (at + n) * ch), n)
            produced += r.pull(out, produced, out.size / 2 - produced)
            at += n
        }
        r.endOfInput()
        produced += r.pull(out, produced, out.size / 2 - produced)
        // Length: 48 000 frames per second, within 1 sample per second.
        assertTrue("produced $produced", abs(produced - 48_000 * seconds) <= seconds)
        // Level, away from the edges: left = 1 kHz at 0.5 plus 500 Hz at 0.5 × 0.707; right = only the centre at 0.5 × 0.707.
        var errL = 0.0; var errR = 0.0
        for (i in 4_800 until produced - 4_800) {
            val c = 0.5 * 0.70710677 * sin(2 * PI * 500 * i / 48_000.0)
            val l = 0.5 * sin(2 * PI * 1000 * i / 48_000.0) + c
            errL = maxOf(errL, abs(out[i * 2] - l)); errR = maxOf(errR, abs(out[i * 2 + 1] - c))
        }
        assertTrue("left error $errL, right error $errR", errL < 1e-3 && errR < 1e-3)
        // The centre tone alone is -3.01 dB in each side.
        val rmsR = sqrt((4_800 until produced - 4_800).sumOf { (out[it * 2 + 1] * out[it * 2 + 1]).toDouble() } / (produced - 9_600))
        assertEquals(20 * log10(0.5 / sqrt(2.0)) - 3.0103, 20 * log10(rmsR), 0.05)
    }

    @Test fun loudClipsAreClippedCleanlyNeverWrapped() {
        val mix = render(clip.copy(volume = 10.0), 0, 64, l = 0.5f, r = -0.9f)
        ClipSound.clip(mix, mix.size)
        assertTrue(mix.indices.all { mix[it] == if (it % 2 == 0) 1f else -1f })
        val nan = floatArrayOf(Float.NaN, 2f, -3f, 0.5f)
        ClipSound.clip(nan, 4)
        assertTrue(floatArrayOf(0f, 1f, -1f, 0.5f).contentEquals(nan))
    }

    @Test fun soloAndMuteRulesMuteWins() {
        var t = timeline()
        val (a1, a2) = t.tracksOf(TrackKind.AUDIO)
        a2.let { assertEquals("Audio 2", it.name) }
        fun heard(tl: Timeline) = AudioMixPlan.segments(tl, 48_000, 1024).map { it.mediaId }.toSet()
        assertEquals(setOf("v", "s"), heard(t))
        // Solo Audio 2: only it plays.
        t = TrackEdits.setSolo(t, a2.id, true).ok()
        assertEquals(setOf("s"), heard(t))
        // Solo both: both play.
        assertEquals(setOf("v", "s"), heard(TrackEdits.setSolo(t, a1.id, true).ok()))
        // Mute wins over solo: the soloed track that is also muted is silent, and the other is not soloed, so nothing plays.
        val mutedSolo = TrackEdits.setMuted(t, a2.id, true).ok()
        assertEquals(emptySet<String>(), heard(mutedSolo))
        assertFalse(AudioMixPlan.hasAudibleAudio(mutedSolo))
        // Unsolo: back to both.
        assertEquals(setOf("v", "s"), heard(TrackEdits.setSolo(t, a2.id, false).ok()))
    }

    @Test fun theMainTrackSpeakerMutesClipSoundButNotExtractedSound() {
        var t = timeline()
        val main = t.tracks.last { it.kind == TrackKind.VIDEO }
        t = TrackEdits.setMuted(t, main.id, true).ok()
        assertEquals(setOf("s"), AudioMixPlan.segments(t, 48_000, 1024).map { it.mediaId }.toSet())
        // Extract audio: the extracted clip isn't linked, so it plays; the video's own sound stays silent.
        val video = main.clips.first()
        val r = AudioEdits.extract(TrackEdits.setMuted(timeline(), main.id, false).ok(), video.id, true) as EditResult.Applied
        val extracted = r.selection!!.single()
        val segs = AudioMixPlan.segments(r.timeline, 48_000, 1024)
        assertEquals(setOf(extracted, song(r.timeline).id), segs.map { it.clipId }.toSet())
        val muted = TrackEdits.setMuted(r.timeline, main.id, true).ok()
        assertTrue(AudioMixPlan.segments(muted, 48_000, 1024).any { it.clipId == extracted })
    }

    @Test fun sixSincStreamsResampleFasterThanRealTime() {
        // Preview runs six 44.1 kHz sources through the export-quality resampler. On this JVM, mixing must take
        // well under the sound's own length; the phone's figure is checked by the owner (smooth with 6 tracks).
        val streams = List(6) { SincResampler(44_100, 2) }
        val chunk = FloatArray(1_024 * 2) { (sin(it * 0.01)).toFloat() }
        val out = FloatArray(4_096 * 2)
        repeat(2) { // warm-up, then measure
            val start = System.nanoTime()
            var frames = 0L
            while (frames < 44_100L * 5) {
                for (s in streams) { s.push(chunk, 1_024); s.pull(out, 0, 4_096) }
                frames += 1_024
            }
            val seconds = (System.nanoTime() - start) / 1e9
            println("6 × 44.1 kHz sinc streams: 5 s of sound in ${"%.3f".format(seconds)} s")
            assertTrue("too slow: $seconds s for 5 s", seconds < 5.0)
        }
    }

    private fun timeline(): Timeline {
        var t = ClipPlacement.addMedia(Timeline(), fm, MediaSource("v", MediaType.VIDEO, 4_000_000, true), 0).ok()
        t = ClipPlacement.addMedia(t, fm, MediaSource("s", MediaType.AUDIO, 10_000_000, true), 0).ok()
        return t
    }

    private fun song(t: Timeline): Clip = t.allClips().first { it.second.mediaId == "s" }.second
}
