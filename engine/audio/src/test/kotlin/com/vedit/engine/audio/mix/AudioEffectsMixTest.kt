package com.vedit.engine.audio.mix

import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.model.audio.VoicePreset
import com.vedit.core.model.timeline.AudioEffectEdits
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.dsp.MasterLimiter
import com.vedit.engine.audio.mix.Analysis.db
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** AUD-08..AUD-13, AUD-17 (M4 Part B): the clip effects, ducking, normalize and the limiter in the shared mixer. */
class AudioEffectsMixTest {
    private fun clip(id: String, media: String, startUs: Long, endUs: Long, fx: AudioEffects = AudioEffects.NONE, volume: Double = 1.0) =
        Clip(id, media, ClipKind.AUDIO, startUs, endUs, 0, 600_000_000, volume = volume, effects = fx)

    private fun timeline(vararg tracks: List<Clip>) =
        Timeline(tracks = tracks.mapIndexed { i, c -> Track("t$i", TrackKind.AUDIO, "Audio ${i + 1}", clips = c) })

    private fun engine(vararg signals: Pair<String, (Long) -> Pair<Float, Float>>, measure: Boolean = false) =
        MixEngine(FakeOpener(signals.toMap()), measure)

    private fun media(vararg ids: String) = ids.associateWith { mediaItem(it) }

    private fun EditResult.ok(): Timeline = (this as EditResult.Applied).timeline

    /** The [hz] level (dB) of a 0.1 tone through a 2 s clip with [fx], measured over its second half. */
    private fun toneLevel(fx: AudioEffects, hz: Double): Double {
        val out = engine("a" to Signals.tone(hz, 0.1)).render(timeline(listOf(clip("c", "a", 0, 2_000_000, fx))), media("a"), 0, 96_000)
        return db(Analysis.toneAmplitude(out, 48_000, 96_000, hz))
    }

    @Test fun equalizerBassAndTrebleRaiseTheirBandBySixDbAndLeaveOneKilohertz() {
        val bass = AudioEffects(bassDb = 6.0)
        val treble = AudioEffects(trebleDb = 6.0)
        val none = AudioEffects.NONE
        val bass60 = toneLevel(bass, 60.0) - toneLevel(none, 60.0)
        val bass1k = toneLevel(bass, 1_000.0) - toneLevel(none, 1_000.0)
        val treble10k = toneLevel(treble, 10_000.0) - toneLevel(none, 10_000.0)
        val treble1k = toneLevel(treble, 1_000.0) - toneLevel(none, 1_000.0)
        println("EQ: bass +6 → 60 Hz %+.2f dB, 1 kHz %+.2f dB; treble +6 → 10 kHz %+.2f dB, 1 kHz %+.2f dB".format(bass60, bass1k, treble10k, treble1k))
        assertEquals(6.0, bass60, 0.5)
        assertEquals(0.0, bass1k, 0.5)
        assertEquals(6.0, treble10k, 0.5)
        assertEquals(0.0, treble1k, 0.5)
    }

    @Test fun pitchUpTwelveTurns440Into880AtTheSameLength() {
        val t = timeline(listOf(clip("c", "a", 0, 2_000_000, AudioEffects(pitchSemitones = 12.0))))
        val out = engine("a" to Signals.tone(440.0, 0.3)).render(t, media("a"), 0, 120_000)
        val hz = Analysis.peakHz(out, 24_000, 72_000, 400.0, 1_000.0, 1.0).let { Analysis.peakHz(out, 24_000, 72_000, it - 2, it + 2, 0.1) }
        val first = (0 until 120_000).first { abs(out[it * 2]) > 0.05f }
        val last = (0 until 120_000).last { abs(out[it * 2]) > 0.05f }
        val length = last - first + 1
        println("Pitch +12: 440 Hz → %.1f Hz; sound from frame %d to %d (%d frames, clip 96000)".format(hz, first, last, length))
        assertEquals(880.0, hz, 8.8)
        assertEquals(96_000.0, length.toDouble(), 960.0)
    }

    @Test fun evenOutShrinksTheGapBetweenQuietAndLoudPassagesByItsRatio() {
        // 2 s at −30 dBFS RMS, then 2 s at −6 dBFS RMS (1 kHz).
        val quiet = Math.pow(10.0, -30 / 20.0) * sqrt(2.0)
        val loud = Math.pow(10.0, -6 / 20.0) * sqrt(2.0)
        val signal: (Long) -> Pair<Float, Float> = { n ->
            val v = ((if (n < 96_000) quiet else loud) * kotlin.math.sin(2 * Math.PI * 1_000 * n / 48_000)).toFloat(); v to v
        }
        fun gap(amount: Double): Double {
            val out = engine("a" to signal).render(timeline(listOf(clip("c", "a", 0, 4_000_000, AudioEffects(evenOut = amount)))), media("a"), 0, 192_000)
            return db(Analysis.rms(out, 144_000, 192_000)) - db(Analysis.rms(out, 48_000, 96_000))
        }
        val dry = gap(0.0)
        val full = gap(1.0)
        val half = gap(0.5)
        println("Even out: gap %.2f dB dry, %.2f dB at 50%%, %.2f dB at 100%%".format(dry, half, full))
        assertEquals(24.0, dry, 0.1)
        // Documented: the gap is divided by the ratio 1 + 4 × amount (DECISIONS.md).
        assertEquals(24.0 / 5, full, 0.5)
        assertEquals(24.0 / 3, half, 0.5)
    }

    @Test fun at1000PercentVolumeNoSampleGoesAboveMinusOneDbfs() {
        // A 0.8 tone at 1000% starting abruptly after silence, and noise at 1000% on a second track.
        val t = timeline(
            listOf(clip("c", "a", 500_000, 2_000_000, volume = 10.0)),
            listOf(clip("d", "b", 1_000_000, 2_000_000, volume = 10.0)),
        )
        val out = engine("a" to Signals.tone(1_000.0, 0.8), "b" to Signals.noise(0.5)).render(t, media("a", "b"), 0, 120_000)
        val peak = out.maxOf { abs(it) }
        println("Limiter: peak %.5f (%.3f dBFS), ceiling %.5f".format(peak, db(peak.toDouble()), MasterLimiter.CEILING))
        assertTrue("peak $peak", peak <= MasterLimiter.CEILING)
        assertTrue("loud, not silenced: $peak", peak > 0.85f)
        // The gain never steps: from one frame to the next the tone's level changes by less than 1%.
        val env = (30_000 until 46_000).map { Analysis.toneAmplitude(out, it, it + 48, 1_000.0) }
        println("Limiter: tone amplitude over the steady part from %.4f to %.4f".format(env.min(), env.max()))
        assertTrue(env.max() - env.min() < 0.05)
    }

    @Test fun normalizeBringsAClipToMinus14Lufs() {
        val opener = FakeOpener(mapOf("a" to Signals.noise(0.05)))
        val m = media("a")
        var t = timeline(listOf(clip("c", "a", 0, 3_000_000, volume = 0.7)))
        val before = LoudnessScan.clip(opener, t, m, "c")!!
        t = AudioEffectEdits.normalize(t, "c", before).ok()
        val after = LoudnessScan.clip(opener, t, m, "c")!!
        println("Normalize: %.2f LUFS → %.2f LUFS (volume %.3f)".format(before, after, t.clip("c")!!.volume))
        assertEquals(-14.0, after, 0.5)
        // Silence can't be normalized.
        val silent = LoudnessScan.clip(FakeOpener(mapOf("a" to Signals.constant(0f, 0f))), t, m, "c")!!
        assertTrue(AudioEffectEdits.normalize(t, "c", silent) is EditResult.Rejected)
    }

    private val music = "m" to Signals.tone(5_000.0, 0.2)
    private val voice = "v" to Signals.voice(0.4)

    /** Music (5 kHz) 0–8 s on track 1, a voice that ducks by [duckDb] 2–4 s on track 2. */
    private fun duckingTimeline(duckDb: Double = -12.0) = timeline(
        listOf(clip("music", "m", 0, 8_000_000)),
        listOf(clip("voice", "v", 2_000_000, 4_000_000, AudioEffects(ducking = true, duckingDb = duckDb))),
    )

    private fun musicLevels(t: Timeline): Triple<Double, Double, Double> {
        val out = engine(music, voice).render(t, media("m", "v"), 0, 384_000)
        val base = Analysis.toneAmplitude(out, 48_000, 91_200, 5_000.0)
        val during = Analysis.toneAmplitude(out, 120_000, 182_400, 5_000.0)
        val after = Analysis.toneAmplitude(out, 288_000, 360_000, 5_000.0)
        return Triple(base, during, after)
    }

    @Test fun duckingLowersTheMusicByTheSetAmountWhileTheVoiceSoundsAndReleasesAfter() {
        for (amount in listOf(-12.0, -6.0, -24.0)) {
            val (base, during, after) = musicLevels(duckingTimeline(amount))
            println("Ducking %.0f dB: music during the voice %+.2f dB, after %+.2f dB".format(amount, db(during / base), db(after / base)))
            assertEquals(amount, db(during / base), 1.0)
            assertEquals(0.0, db(after / base), 1.0)
        }
    }

    @Test fun aMutedOrUnsoloedVoiceDucksNothing() {
        val t = duckingTimeline()
        val muted = t.copy(tracks = t.tracks.map { if (it.id == "t1") it.copy(muted = true) else it })
        val (b1, d1, _) = musicLevels(muted)
        val soloMusic = t.copy(tracks = t.tracks.map { if (it.id == "t0") it.copy(solo = true) else it })
        val (b2, d2, _) = musicLevels(soloMusic)
        println("Ducking: muted voice %+.2f dB, un-soloed voice %+.2f dB".format(db(d1 / b1), db(d2 / b2)))
        assertEquals(0.0, db(d1 / b1), 0.2)
        assertEquals(0.0, db(d2 / b2), 0.2)
    }

    /** A 1 ms burst at the clip's start, then silence. */
    private val burst: (Long) -> Pair<Float, Float> = { n -> if (n in 0 until 48) 0.5f to 0.5f else 0f to 0f }

    @Test fun echoRepeatsAtTheSetDelay() {
        for (delay in listOf(120.0, 300.0, 750.0)) {
            val t = timeline(listOf(clip("c", "a", 0, 2_000_000, AudioEffects(echoDelayMs = delay, echoAmount = 0.5))))
            val out = engine("a" to burst).render(t, media("a"), 0, 120_000)
            val first = (480 until 120_000).first { abs(out[it * 2]) > 0.05f }
            println("Echo %.0f ms: first repeat at frame %d (%.2f ms)".format(delay, first, first / 48.0))
            assertEquals(delay * 48, first.toDouble(), 48.0)
        }
    }

    @Test fun reverbAndEchoTailsRingOnAfterTheClipEnds() {
        fun tail(fx: AudioEffects): Pair<Double, Double> {
            val t = timeline(listOf(clip("c", "a", 0, 1_000_000, fx)))
            val out = engine("a" to Signals.noise(0.2)).render(t, media("a"), 0, 480_000)
            return db(Analysis.rms(out, 52_800, 76_800)) to db(Analysis.rms(out, 432_000, 480_000) + 1e-12)
        }
        val dry = tail(AudioEffects.NONE)
        val hall = tail(AudioEffects(reverbRoom = ReverbRoom.HALL, reverbAmount = 0.8))
        val echo = tail(AudioEffects(echoDelayMs = 300.0, echoAmount = 0.5))
        println("Tails 0.1–0.6 s after the clip: dry %.1f dB, hall %.1f dB, echo %.1f dB; 9–10 s: hall %.1f dB, echo %.1f dB"
            .format(dry.first, hall.first, echo.first, hall.second, echo.second))
        assertTrue(dry.first < -200)
        assertTrue(hall.first > -40)
        assertTrue(echo.first > -40)
        // …and then they end.
        assertTrue(hall.second < -90 && echo.second < -90)
    }

    @Test fun allTwelveVoiceEffectsDifferFromTheDrySoundAndFromEachOther() {
        // A voice-like sound, 0.3 s on and 0.3 s off, 1.8 s long; rendered with 1.2 s after it for the tails.
        val gated: (Long) -> Pair<Float, Float> = { n -> if ((n / 14_400) % 2 == 0L) Signals.voice(0.3)(n) else 0f to 0f }
        fun spectrogram(fx: AudioEffects): Array<DoubleArray> {
            val t = timeline(listOf(clip("c", "a", 0, 1_800_000, fx)))
            return Analysis.spectrogram(engine("a" to gated).render(t, media("a"), 0, 144_000), 144_000)
        }
        val dry = spectrogram(AudioEffects.NONE)
        val wet = VoicePreset.entries.associateWith { spectrogram(AudioEffects(voice = it)) }
        val names = VoicePreset.entries
        var smallest = Double.MAX_VALUE
        println("Voice effects, spectral difference in dB (mean |Δ| over a 24-band spectrogram):")
        for (a in names) {
            val fromDry = Analysis.spectralDifference(dry, wet.getValue(a))
            val row = names.joinToString(" ") { b -> "%5.1f".format(Analysis.spectralDifference(wet.getValue(a), wet.getValue(b))) }
            println("%-12s dry %5.1f | %s".format(a.label, fromDry, row))
            assertTrue("${a.label} vs dry: $fromDry", fromDry >= MIN_DIFFERENCE_DB)
            smallest = minOf(smallest, fromDry)
            for (b in names) if (a != b) {
                val d = Analysis.spectralDifference(wet.getValue(a), wet.getValue(b))
                assertTrue("${a.label} vs ${b.label}: $d", d >= MIN_DIFFERENCE_DB)
                smallest = minOf(smallest, d)
            }
        }
        println("Smallest difference: %.2f dB (threshold %.1f dB)".format(smallest, MIN_DIFFERENCE_DB))
        // Strength 0 is the dry sound.
        assertEquals(0.0, Analysis.spectralDifference(dry, spectrogram(AudioEffects(voice = VoicePreset.ROBOT, voiceStrength = 0.0))), 1e-9)
    }

    @Test fun playbackStartedMidClipMatchesTheExportAtThatMoment() {
        val signals = arrayOf(
            "a" to { n: Long -> val (l, r) = Signals.tone(330.0, 0.2)(n); val (x, _) = Signals.noise(0.05)(n); (l + x) to (r - x) },
            "v" to Signals.voice(0.3),
            "b" to Signals.noise(0.1, seed = 3),
        )
        val t = timeline(
            listOf(clip("a1", "a", 0, 8_000_000, AudioEffects(bassDb = 6.0, evenOut = 0.6, reverbRoom = ReverbRoom.HALL, reverbAmount = 0.5, pitchSemitones = 3.0))),
            listOf(clip("v1", "v", 1_000_000, 6_000_000, AudioEffects(voice = VoicePreset.ROBOT, ducking = true))),
            listOf(clip("b1", "b", 0, 8_000_000, AudioEffects(echoAmount = 0.4, echoDelayMs = 250.0, trebleDb = 4.0, voice = VoicePreset.CAVE))),
        )
        val m = media("a", "v", "b")
        val export = engine(*signals).render(t, m, 0, 384_000, block = 4_096)
        for (startUs in listOf(1_050_000L, 3_300_000L, 6_200_000L)) {
            val from = AudioTime.sampleAt(startUs)
            val preview = engine(*signals).render(t, m, from, 48_000, block = 1_024)
            var err = 0.0; var sig = 0.0
            for (k in 0 until 48_000 * 2) {
                val e = export[(from * 2 + k).toInt()].toDouble()
                err += (preview[k] - e).let { it * it }; sig += e * e
            }
            val ratio = 10 * kotlin.math.log10(err / sig + 1e-30)
            println("Seek to %.2f s: difference %.1f dB below the signal".format(startUs / 1e6, -ratio))
            assertTrue("difference only ${-ratio} dB below at $startUs", ratio <= -30.0)
        }
    }

    @Test fun sixTracksWithEffectsMixWithoutAllocatingAndFasterThanRealTime() {
        class Tone(private var n: Long, private val hz: Double) : ClipSource {
            override fun mixInto(out: FloatArray, offset: Int, frames: Int, temp: FloatArray) {
                for (k in 0 until frames) {
                    val v = (0.1 * kotlin.math.sin(2 * Math.PI * hz * (n + k) / 48_000)).toFloat()
                    out[(offset + k) * 2] += v; out[(offset + k) * 2 + 1] += v
                }
                n += frames
            }
            override fun close() {}
        }
        val opener = ClipSourceOpener { item, us, _, _ -> Tone(AudioTime.sampleAt(us), 100.0 + item.id.hashCode() % 500) }
        val fx = AudioEffects(bassDb = 4.0, middleDb = -2.0, trebleDb = 3.0, evenOut = 0.5, reverbRoom = ReverbRoom.HALL, reverbAmount = 0.4)
        val t = timeline(*Array(6) { i -> listOf(clip("c$i", "m$i", 0, 60_000_000, fx)) })
        val m = (0 until 6).associate { "m$it" to mediaItem("m$it") }
        val engine = MixEngine(opener)
        val buf = FloatArray(1_024 * 2)
        var at = 0L
        repeat(200) { engine.mix(t, m, emptySet(), 0.0, at, 1_024, buf); at += 1_024 } // warm up
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = bean.getThreadAllocatedBytes(Thread.currentThread().id)
        val start = System.nanoTime()
        val blocks = 235 // 5 s
        repeat(blocks) { engine.mix(t, m, emptySet(), 0.0, at, 1_024, buf); at += 1_024 }
        val seconds = (System.nanoTime() - start) / 1e9
        val allocated = bean.getThreadAllocatedBytes(Thread.currentThread().id) - before
        println("6 tracks × (equalizer, Even out, reverb): 5 s of sound mixed in %.3f s, %d bytes allocated".format(seconds, allocated))
        assertTrue("allocated $allocated bytes while mixing", allocated < 1_024)
        assertTrue("too slow: $seconds s for 5 s", seconds < 5.0)
    }

    companion object {
        /** Two sounds whose spectrograms differ by less than this are too alike to tell apart easily. */
        const val MIN_DIFFERENCE_DB = 3.0
    }
}
