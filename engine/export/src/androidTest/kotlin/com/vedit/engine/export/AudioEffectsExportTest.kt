package com.vedit.engine.export

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.audio.AudioEffects
import com.vedit.core.model.audio.LoudnessTarget
import com.vedit.core.model.audio.ReverbRoom
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.engine.audio.AudioSnapshot
import com.vedit.engine.audio.dsp.LoudnessMeter
import com.vedit.engine.audio.dsp.MasterLimiter
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlanner
import com.vedit.engine.render.RenderProject
import com.vedit.engine.render.plan.DecodeBudget
import com.vedit.engine.render.text.TextRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * M4 Part B on an emulator or phone: clip effects, ducking and export loudness through [Exporter], decoded back like
 * a player does. Sources are 48 kHz WAVs:
 *
 * - 0–3 s: 60 Hz and 1 kHz at 0.1 each, Bass +6 dB → the 60 Hz tone is 5.9 dB louder than the 1 kHz one (±1 dB);
 * - 3–6 s: 440 Hz at 0.2, Pitch +12 → 880 Hz (±1%);
 * - 6–11 s: a 5 kHz tone at 0.15 with Even out 50% and Room reverb 30% ("music"), and 7.5–9 s a voice-like sound
 *   (200 Hz harmonics, amplitude-modulated) that ducks by 12 dB → the 5 kHz level drops 12 ± 1 dB while it speaks;
 * - Loudness: Social media (−14 LUFS): the decoded export measures −14 ± 1 LUFS (BS.1770) and no sample is above
 *   −1 dBFS.
 */
@RunWith(AndroidJUnit4::class)
class AudioEffectsExportTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "audio-fx-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun wav(name: String, seconds: Int, signal: (Long) -> Double): MediaItem {
        val file = File(dir, "$name.wav").also { ExportFixtures.wavOf(it, 48_000, 48_000L * seconds, signal) }
        val us = seconds * 1_000_000L
        return MediaItem(name, Uri.fromFile(file).toString(), file.name, MediaType.AUDIO,
            MediaMetadata(container = "WAV", durationUs = us, audioCodec = "audio/raw", sizeBytes = file.length()),
            Fingerprint(file.length(), us, "a", "b"), 0)
    }

    @Test fun equalizerPitchDuckingAndLoudnessAreHeardAsSetInTheExport() {
        val twoTones = wav("eq", 3) { n -> 0.1 * sin(2 * PI * 60 * n / 48_000) + 0.1 * sin(2 * PI * 1_000 * n / 48_000) }
        val a440 = wav("pitch", 3) { n -> 0.2 * sin(2 * PI * 440 * n / 48_000) }
        val music = wav("music", 5) { n -> 0.15 * sin(2 * PI * 5_000 * n / 48_000) }
        val voice = wav("voice", 2) { n ->
            val t = n / 48_000.0
            var v = 0.0
            for (h in 1..8) v += sin(2 * PI * 200 * h * t) / h
            0.3 * (0.6 + 0.4 * sin(2 * PI * 3 * t)) * v / 2.7
        }
        val media = listOf(twoTones, a440, music, voice).associateBy { it.id }
        fun clip(id: String, item: MediaItem, start: Long, end: Long, fx: AudioEffects) =
            Clip(id, item.id, ClipKind.AUDIO, start, end, 0, item.metadata.durationUs, effects = fx)
        val t = Timeline(listOf(
            Track("a1", TrackKind.AUDIO, "Effects", listOf(
                clip("eq", twoTones, 0, 3_000_000, AudioEffects(bassDb = 6.0)),
                clip("pitch", a440, 3_000_000, 6_000_000, AudioEffects(pitchSemitones = 12.0)),
                clip("music", music, 6_000_000, 11_000_000, AudioEffects(evenOut = 0.5, reverbRoom = ReverbRoom.ROOM, reverbAmount = 0.3)),
            )),
            Track("a2", TrackKind.AUDIO, "Voice", listOf(clip("voice", voice, 7_500_000, 9_000_000, AudioEffects.VOICEOVER))),
        ), nextId = 100)

        val out = File(dir, "fx.mp4")
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Effects", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()),
            plan, encoder, DecodeBudget.FALLBACK, loudness = LoudnessTarget.SOCIAL)
        val exporter = Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}
        exporter.run()
        val measured = exporter.measuredLufs
        Log.i(TAG, "Loudness pass measured $measured LUFS before the master gain")
        assertTrue("measured $measured", measured != null && measured.isFinite())

        val ex = MediaExtractor().apply { setDataSource(out.path) }
        val formats = (0 until ex.trackCount).map { ex.getTrackFormat(it) }
        val audioIndex = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
        ex.selectTrack(audioIndex)
        val pcm = DecodedSound.decodeAll(ex, formats[audioIndex], 11_000_000)
        ex.release()
        val rate = pcm.rate
        fun at(us: Long) = (us * rate / 1_000_000).toInt()
        fun amp(fromUs: Long, toUs: Long, hz: Double): Double {
            val a = at(fromUs); val n = at(toUs) - a
            var re = 0.0; var im = 0.0; var ws = 0.0
            for (k in 0 until n) {
                val w = 0.5 - 0.5 * cos(2 * PI * k / (n - 1))
                val v = pcm.left[a + k] * w
                val ph = 2 * PI * hz * (a + k) / rate
                re += v * cos(ph); im += v * sin(ph); ws += w
            }
            return 2 * sqrt(re * re + im * im) / ws
        }
        fun db(x: Double) = 20 * log10(x)

        // Equalizer: Bass +6 dB at 60 Hz, 1 kHz unchanged (the 180 Hz shelf gives +5.92 dB at 60 Hz).
        val eq = db(amp(500_000, 2_500_000, 60.0)) - db(amp(500_000, 2_500_000, 1_000.0))
        Log.i(TAG, "Equalizer: 60 Hz is %.2f dB above 1 kHz (expected +5.92)".format(eq))
        assertEquals(5.92, eq, 1.0)

        // Pitch +12: 440 Hz → 880 Hz.
        var best = 0.0; var bestHz = 0.0
        var f = 820.0
        while (f <= 940.0) { val a = amp(3_500_000, 5_500_000, f); if (a > best) { best = a; bestHz = f }; f += 0.5 }
        Log.i(TAG, "Pitch +12: peak at %.1f Hz (expected 880)".format(bestHz))
        assertEquals(880.0, bestHz, 8.8)

        // Ducking: the 5 kHz music while the voice speaks (8.0–8.9 s) against before it (6.6–7.4 s) and after (10.2–10.9 s).
        val before = amp(6_600_000, 7_400_000, 5_000.0)
        val during = amp(8_000_000, 8_900_000, 5_000.0)
        val after = amp(10_200_000, 10_900_000, 5_000.0)
        Log.i(TAG, "Ducking: %.2f dB while the voice speaks, %.2f dB after".format(db(during / before), db(after / before)))
        assertEquals(-12.0, db(during / before), 1.0)
        assertEquals(0.0, db(after / before), 1.0)

        // Loudness: −14 LUFS ± 1 LU (BS.1770 on the decoded sound; both channels carry the same signal).
        val meter = LoudnessMeter()
        val n = minOf(pcm.left.size, at(11_000_000))
        val stereo = FloatArray(n * 2) { pcm.left[it / 2] }
        meter.add(stereo, 0, n)
        val lufs = meter.integrated()
        val peak = pcm.peak(0, 11_000_000)
        Log.i(TAG, "Export: %.2f LUFS integrated, peak %.4f (%.2f dBFS)".format(lufs, peak, db(peak.toDouble())))
        assertEquals(-14.0, lufs, 1.0)
        assertTrue("peak $peak above -1 dBFS", peak <= MasterLimiter.CEILING)
    }

    private companion object { const val TAG = "AudioEffectsExportTest" }
}
