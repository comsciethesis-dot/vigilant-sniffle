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
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.audio.AudioGain
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import com.vedit.core.model.timeline.AudioEdits
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.model.visual.ClipVisual
import com.vedit.engine.audio.AudioSnapshot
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
import kotlin.math.abs
import kotlin.math.log10

/**
 * M4 Part A on an emulator or phone: the shared mixer's volume, fade, volume keyframes, mute, solo and Extract audio,
 * exported through [Exporter] and decoded back like a player does. A 1 kHz tone (peak 0.5, 44.1 kHz, so the resampler
 * is in the path) is laid out so each feature has its own second:
 *
 * - 0–2 s at 50%: −6.02 dB; 2–4 s with a 1 s fade in: −12.04 dB halfway (p²), 0 dB after;
 * - 4–6 s with volume keyframes 100% → 0% over a second, interpolated in dB: about −30.1 dB halfway, silent after;
 * - 6–8 s: the sound extracted from a video clip (its own sound then at 0%), starting with the picture;
 * - a muted-and-soloed track and an un-soloed track play the tone all along and must not be heard.
 *
 * Levels are checked within 1 dB at six times, silence where expected, and the extracted sound's start against its
 * video within one frame.
 */
@RunWith(AndroidJUnit4::class)
class AudioMixExportTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "audio-mix-test").apply { deleteRecursively(); mkdirs() }
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
    private val fm = FrameMath(settings.frameRate)

    @After fun tearDown() { dir.deleteRecursively() }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long, w: Int? = null, h: Int? = null, audioCodec: String? = null) = MediaItem(
        id, Uri.fromFile(file).toString(), file.name, type,
        MediaMetadata(container = file.extension.uppercase(), durationUs = durationUs, width = w, height = h, audioCodec = audioCodec, sizeBytes = file.length()),
        Fingerprint(file.length(), durationUs, "a", "b"), 0,
    )

    private fun export(t: Timeline, media: Map<String, MediaItem>, out: File) {
        val plan = ExportPlanner.plan(settings, t).getOrThrow()
        val encoder = when (val d = EncoderSupport.choose(settings.resolution, settings.frameRate)) {
            is EncoderDecision.Use -> d.name
            is EncoderDecision.Refuse -> { fail(d.reason); "" }
        }
        val job = ExportJob("p", "Audio", t, settings, RenderProject(media, settings.resolution, emptyMap()), AudioSnapshot(t, media, emptySet()), plan, encoder, DecodeBudget.FALLBACK)
        Exporter(context.contentResolver, TextRenderer.get(context), job, out, { false }, { 0 }) {}.run()
    }

    @Test fun volumeFadesKeyframesMuteSoloAndExtractAreHeardAsSetInTheExport() {
        val tone = File(dir, "tone.wav").also { ExportFixtures.tone(it, 44_100, 8_000, 1_000, 0.5) }
        val picture = File(dir, "picture.mp4").also { ExportFixtures.h264Mp4(it, 640, 360, 30, 60, seed = 2) }
        val toneItem = item("tone", tone, MediaType.AUDIO, 8_000_000)
        // A video with sound, made by the exporter itself: 2 s of picture with the tone.
        val withSound = File(dir, "with-sound.mp4")
        val pic = item("pic", picture, MediaType.VIDEO, 2_000_000, 640, 360)
        export(Timeline(listOf(
            Track("v", TrackKind.VIDEO, "Video 1", listOf(Clip("p", "pic", ClipKind.VIDEO, 0, 2_000_000, 0, 2_000_000))),
            Track("a", TrackKind.AUDIO, "Audio 1", listOf(Clip("s", "tone", ClipKind.AUDIO, 0, 2_000_000, 0, 8_000_000))),
        )), mapOf("pic" to pic, "tone" to toneItem), withSound)
        val video = item("vid", withSound, MediaType.VIDEO, 2_000_000, 1280, 720, audioCodec = "AAC")
        val media = mapOf("tone" to toneItem, "vid" to video)

        fun tone(id: String, start: Long, end: Long) = Clip(id, "tone", ClipKind.AUDIO, start, end, start, 8_000_000)
        val ramp = listOf(Keyframe(0, KeyValues.of(ClipVisual.DEFAULT, 1.0)), Keyframe(1_000_000, KeyValues.of(ClipVisual.DEFAULT, 0.0)))
        var t = Timeline(listOf(
            Track("main", TrackKind.VIDEO, "Video 1", listOf(Clip("cv", "vid", ClipKind.VIDEO, 6_000_000, 8_000_000, 0, 2_000_000, linkId = "L1"))),
            Track("a1", TrackKind.AUDIO, "Tone", listOf(
                tone("half", 0, 2_000_000).copy(volume = 0.5),
                tone("fade", 2_000_000, 4_000_000).copy(fadeInUs = 1_000_000),
                tone("ramp", 4_000_000, 6_000_000).copy(keyframes = ramp),
            ), solo = true),
            Track("a2", TrackKind.AUDIO, "Muted and soloed", listOf(tone("m", 0, 8_000_000)), muted = true, solo = true),
            Track("a3", TrackKind.AUDIO, "Not soloed", listOf(tone("n", 0, 8_000_000))),
            Track("snd", TrackKind.AUDIO, "Video sound", listOf(Clip("cs", "vid", ClipKind.AUDIO, 6_000_000, 8_000_000, 0, 2_000_000, linkId = "L1"))),
        ), nextId = 100)
        // Extract audio: a new clip with the video's sound on the top audio track (soloed), the video's own sound at 0%.
        val r = AudioEdits.extract(t, "cv", hasSound = true) as EditResult.Applied
        t = r.timeline
        val extracted = t.clip(r.selection!!.single())!!
        assertEquals("a1", t.trackOf(extracted.id)!!.id)
        assertEquals(0.0, t.clip("cs")!!.volume, 0.0)

        val out = File(dir, "mix.mp4")
        export(t, media, out)

        val ex = MediaExtractor().apply { setDataSource(out.path) }
        val formats = (0 until ex.trackCount).map { ex.getTrackFormat(it) }
        val audioIndex = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC }
        ex.selectTrack(audioIndex)
        val pcm = DecodedSound.decodeAll(ex, formats[audioIndex], 8_000_000)
        ex.release()

        val ref = 20 * log10(0.5 / Math.sqrt(2.0)) // the tone at 100%: −9.03 dBFS RMS
        fun level(atUs: Long) = pcm.rmsDb(atUs) - ref
        val expected = listOf(
            1_000_000L to AudioGain.toDb(0.5),                   // −6.02
            2_500_000L to AudioGain.toDb(AudioGain.fadeCurve(0.5)), // −12.04
            3_500_000L to 0.0,
            4_500_000L to AudioGain.toDb(AudioGain.lerpDb(1.0, 0.0, 0.5)), // ≈ −30.1
            7_000_000L to 0.0,                                    // the extracted sound
        )
        for ((at, db) in expected) {
            val got = level(at)
            Log.i(TAG, "Level at ${at / 1000} ms: %.2f dB (expected %.2f)".format(got, db))
            assertTrue("level at $at us: $got dB, expected $db", abs(got - db) <= 1.0)
        }
        // Silent after the keyframe at 0%: the muted and un-soloed tracks are not heard either.
        val quiet = pcm.peak(5_100_000, 5_950_000)
        Log.i(TAG, "Peak in 5.1–5.95 s: $quiet")
        assertTrue("silent at 0%: peak $quiet", quiet < 1e-3)
        assertTrue("silence at 5.5 s", level(5_500_000) < -60)
        // The extracted sound starts with its picture (6 s), within one frame.
        val onset = pcm.onsetUs(5_900_000, 0.05f)
        Log.i(TAG, "Extracted sound starts at $onset us (picture at 6000000)")
        assertTrue("A/V offset ${onset - 6_000_000} us", abs(onset - 6_000_000) <= fm.timeOf(1))
    }

    private companion object { const val TAG = "AudioMixExportTest" }
}
