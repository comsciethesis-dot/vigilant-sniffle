package com.vedit.engine.export.plan

import com.vedit.core.model.AspectRatio
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ExportOptions
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.Resolution
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

/** EXP-06, EXP-07, EXP-09: export sizes, encoder limits, the detail note, frame conversion and bitrates. */
class ExportOptionsTest {

    @Test fun outputSizesForEveryResolutionAndAspect() {
        val expected = mapOf(
            AspectRatio.LANDSCAPE_16_9 to listOf(1280 to 720, 1920 to 1080, 2560 to 1440, 3840 to 2160),
            AspectRatio.PORTRAIT_9_16 to listOf(720 to 1280, 1080 to 1920, 1440 to 2560, 2160 to 3840),
            AspectRatio.SQUARE_1_1 to listOf(720 to 720, 1080 to 1080, 1440 to 1440, 2160 to 2160),
            AspectRatio.PORTRAIT_4_5 to listOf(720 to 900, 1080 to 1350, 1440 to 1800, 2160 to 2700),
            AspectRatio.STANDARD_4_3 to listOf(960 to 720, 1440 to 1080, 1920 to 1440, 2880 to 2160),
            AspectRatio.CINEMA_21_9 to listOf(1680 to 720, 2520 to 1080, 3360 to 1440, 5040 to 2160),
        )
        for ((aspect, sizes) in expected) {
            // The project's own class differs from each export class in turn.
            val project = ProjectSettings.of(aspect, 1080, FrameRate.FPS_30)
            ExportResolution.entries.zip(sizes).forEach { (res, wh) ->
                assertEquals("$aspect ${res.label}", Resolution(wh.first, wh.second), ExportPlanner.outputSize(project, res))
            }
        }
        // An Original canvas in lowest terms (a 1080×1916 phone clip): the project's own class keeps its exact size.
        val odd = ProjectSettings(AspectRatio(270, 479), Resolution(1080, 1916), FrameRate.FPS_30, originalAspect = true)
        assertEquals(Resolution(1080, 1916), ExportPlanner.outputSize(odd, ExportResolution.P1080))
        assertEquals(Resolution(720, 1278), ExportPlanner.outputSize(odd, ExportResolution.P720))
    }

    @Test fun defaultsAreTheProjectsOwnAndSettingsCanOverride() {
        val project = ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 1080, FrameRate.FPS_29_97)
        assertEquals(ExportOptions(ExportResolution.P1080, FrameRate.FPS_29_97, ExportQuality.AUTO), ExportDefaults().optionsFor(project))
        val fixed = ExportDefaults(ExportResolution.P720, FrameRate.FPS_60, ExportQuality.HIGH)
        assertEquals(ExportOptions(ExportResolution.P720, FrameRate.FPS_60, ExportQuality.HIGH), fixed.optionsFor(project))
        // 29.97 isn't in the list, so it is added in order; 30 is.
        assertEquals(listOf("24", "25", "29.97", "30", "50", "60"), ExportDefaults.frameRateChoices(FrameRate.FPS_29_97).map { it.label })
        assertEquals(listOf("24", "25", "30", "50", "60"), ExportDefaults.frameRateChoices(FrameRate(60, 2)).map { it.label })
    }

    @Test fun optionsAboveTheEncoderLimitsAreDisabledWithTheReason() {
        // As the GT 50 Pro reports: MediaTek hardware up to 3840×3840, software up to 1808×1808.
        val phone = { size: Resolution, _: FrameRate, _: VideoCodec ->
            listOf(encoder("c2.mtk.avc.encoder", true, 3840, size), encoder("c2.android.avc.encoder", false, 1808, size))
        }
        val portrait = ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 1080, FrameRate.FPS_30)
        val choices = ExportAvailability.of(portrait, ExportDefaults().optionsFor(portrait), phone)
        assertTrue(choices.resolutions.all { it.disabledReason == null })
        assertTrue(choices.frameRates.all { it.disabledReason == null })
        // 21:9 4K is 5040 px wide: no encoder takes it.
        val cinema = ProjectSettings.of(AspectRatio.CINEMA_21_9, 1080, FrameRate.FPS_30)
        val wide = ExportAvailability.of(cinema, ExportDefaults().optionsFor(cinema), phone)
        val k4 = wide.resolutions.single { it.value == ExportResolution.P2160 }
        assertEquals(Resolution(5040, 2160), k4.size)
        assertTrue(k4.disabledReason!!, k4.disabledReason!!.contains("c2.mtk.avc.encoder (hardware) supports up to 3840×3840, not 5040×2160"))
        assertNull(wide.resolutions.single { it.value == ExportResolution.P1440 }.disabledReason)
        // A device whose only encoder stops at 1080p, and can't do 1080p above 30 fps.
        val small = { size: Resolution, rate: FrameRate, _: VideoCodec ->
            listOf(encoder("hw", true, 1920, size, maxFps = if (size.width * size.height > 1280 * 720) 30.0 else 60.0, rate = rate))
        }
        val landscape = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30)
        val c = ExportAvailability.of(landscape, ExportDefaults().optionsFor(landscape), small)
        assertEquals(listOf(null, null), c.resolutions.take(2).map { it.disabledReason })
        assertNotNull(c.resolutions.single { it.value == ExportResolution.P1440 }.disabledReason)
        assertNotNull(c.resolutions.single { it.value == ExportResolution.P2160 }.disabledReason)
        val fps60 = c.frameRates.single { it.value == FrameRate.FPS_60 }.disabledReason!!
        assertTrue(fps60, fps60.contains("can't encode 1920×1080 at 60 fps"))
        assertNull(c.frameRates.single { it.value == FrameRate.FPS_30 }.disabledReason)
    }

    @Test fun largerThanTheLargestClipShowsTheDetailNote() {
        val media = mapOf("v" to video("v", 720, 1280, 30.0, 2_000_000), "p" to photo("p", 640, 480))
        val t = timeline(listOf("v" to ClipKind.VIDEO, "p" to ClipKind.IMAGE))
        assertNull(ExportPlanner.detailNote(ExportResolution.P720, t, media))
        assertEquals("Your clips are 720p; exporting larger won't add detail.", ExportPlanner.detailNote(ExportResolution.P1080, t, media))
        assertEquals("Your clips are 720p; exporting larger won't add detail.", ExportPlanner.detailNote(ExportResolution.P2160, t, media))
        // A 4K photo on the timeline: nothing is upscaled.
        val big = media + ("q" to photo("q", 4032, 3024))
        assertNull(ExportPlanner.detailNote(ExportResolution.P2160, timeline(listOf("v" to ClipKind.VIDEO, "q" to ClipKind.IMAGE)), big))
        // Odd sizes are named as they are.
        assertEquals("Your clips are 480p; exporting larger won't add detail.",
            ExportPlanner.detailNote(ExportResolution.P720, timeline(listOf("s" to ClipKind.VIDEO)), mapOf("s" to video("s", 854, 480, 30.0, 1_000_000))))
        assertEquals("2K (1440p)", ExportPlanner.classLabel(1440))
    }

    @Test fun frameRateConversionPicksTheNearestTimelineFrame() {
        val f60 = FrameMath(FrameRate.FPS_60)
        val f30 = FrameMath(FrameRate.FPS_30)
        val f24 = FrameMath(FrameRate.FPS_24)
        val f25 = FrameMath(FrameRate.FPS_25)
        val ntsc = FrameMath(FrameRate.FPS_29_97)
        fun frames(out: FrameMath, tl: FrameMath, n: Int, last: Long = 1_000_000) =
            (0 until n).map { tl.frameOf(FrameRateConversion.timelineTimeFor(it.toLong(), out, tl, last)) }
        // 60 → 30: every second timeline frame.
        assertEquals(listOf(0L, 2, 4, 6, 8), frames(f30, f60, 5))
        // 30 → 60: each frame twice (the tie at the half frame goes to the earlier one).
        assertEquals(listOf(0L, 0, 1, 1, 2, 2), frames(f60, f30, 6))
        // 24 → 30: frames 0,1,2,2,3 (0.8, 1.6, 2.4, 3.2 rounded), repeating every 5.
        assertEquals(listOf(0L, 1, 2, 2, 3, 4, 5, 6, 6, 7), frames(f30, f24, 10))
        // 29.97 → 25 over ten minutes: never more than half a timeline frame from the output time.
        for (n in 0L until 15_000L) {
            val t = f25.timeOf(n)
            val shown = FrameRateConversion.timelineTimeFor(n, f25, ntsc, 1_000_000)
            assertTrue("frame $n", abs(shown - t) <= ntsc.maxSpanUs(1) / 2 + 1)
        }
        // Never past the timeline's last frame.
        assertEquals(f30.timeOf(9), FrameRateConversion.timelineTimeFor(19, f60, f30, 9))
        // Same rate: identity.
        assertEquals(List(30) { it.toLong() }, frames(ntsc, ntsc, 30))
    }

    @Test fun planAtAnotherRateCoversTheWholeTimeline() {
        val project = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_60)
        val t = timeline(listOf("p" to ClipKind.IMAGE), endUs = 10_000_000)
        val plan = ExportPlanner.plan(project, t, ExportOptions(ExportResolution.P720, FrameRate.FPS_30, ExportQuality.STANDARD)).getOrThrow()
        assertEquals(Resolution(1280, 720), plan.resolution)
        assertEquals(300L, plan.frameCount)
        assertEquals(599L, plan.lastTimelineFrame)
        assertEquals(10_000_000L, plan.durationUs)
        // 10 s at 29.97 from a 25 fps timeline: every output frame that starts before the end.
        val p25 = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_25)
        val ntsc = ExportPlanner.plan(p25, t, ExportOptions(ExportResolution.P1080, FrameRate.FPS_29_97, ExportQuality.STANDARD)).getOrThrow()
        assertEquals(300L, ntsc.frameCount) // 299 × 33366.7 µs < 10 s ≤ 300 × 33366.7 µs
        assertTrue(ntsc.durationUs >= 10_000_000)
    }

    @Test fun sizeEstimateForEachQuality() {
        val project = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30)
        val t = timeline(listOf("p" to ClipKind.IMAGE), endUs = 60_000_000)
        fun est(q: ExportQuality, res: ExportResolution = ExportResolution.P1080, rate: FrameRate = FrameRate.FPS_30) =
            ExportPlanner.plan(project, t, ExportOptions(res, rate, q)).getOrThrow()
        // Fixed tables, 60 s with 192 kbps sound.
        assertEquals(8_000_000, est(ExportQuality.SMALLER).videoBitrate)
        assertEquals(16_000_000, est(ExportQuality.STANDARD).videoBitrate)
        assertEquals(24_000_000, est(ExportQuality.HIGH).videoBitrate)
        assertEquals(ExportPlanner.estimateBytes(60_000_000, 16_000_000, 192_000), est(ExportQuality.STANDARD).estimatedBytes)
        assertEquals(121_440_000L, est(ExportQuality.STANDARD).estimatedBytes)
        assertEquals(36_000_000, est(ExportQuality.HIGH, rate = FrameRate.FPS_60).videoBitrate)
        assertEquals(4_000_000, est(ExportQuality.SMALLER, ExportResolution.P720).videoBitrate)
        assertEquals(100_000_000, est(ExportQuality.HIGH, ExportResolution.P2160, FrameRate.FPS_60).videoBitrate)
        // Photos only: Auto falls back to Standard and says so.
        val auto = est(ExportQuality.AUTO)
        assertEquals(16_000_000, auto.videoBitrate)
        assertTrue(auto.bitrateNote, auto.bitrateNote.contains("no video clips"))
        // Other shapes scale by pixel count: 1:1 at 1080 has 9/16 of the pixels.
        assertEquals(9_000_000, ExportBitrates.table(ExportQuality.STANDARD, Resolution(1080, 1080), FrameRate.FPS_30))
        assertEquals(16_000_000, ExportBitrates.table(ExportQuality.STANDARD, Resolution(1080, 1920), FrameRate.FPS_30))
    }

    @Test fun autoMatchesTheSourceSoAnUneditedClipKeepsItsSize() {
        // A TikTok-style clip: 1080×1920, 30 fps, 6.7 MB over 15 s, with sound; the phone reports no bitrate.
        val clip = video("tt", 1080, 1920, 30.0, null, sizeBytes = 6_700_000, durationUs = 15_000_000)
        val media = mapOf("tt" to clip)
        val t = Timeline(listOf(
            Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "tt", ClipKind.VIDEO, 0, 15_000_000, 0, 15_000_000, "l1"))),
            Track("t2", TrackKind.AUDIO, "Audio 1", listOf(Clip("c2", "tt", ClipKind.AUDIO, 0, 15_000_000, 0, 15_000_000, "l1"))),
        ))
        val project = ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 1080, FrameRate.FPS_30, original = true)
        val same = ExportPlanner.plan(project, t, ExportOptions(ExportResolution.P1080, FrameRate.FPS_30, ExportQuality.AUTO), media).getOrThrow()
        val sourceVideo = 6_700_000L * 8 * 1_000_000 / 15_000_000 - ExportBitrates.ASSUMED_SOURCE_AUDIO
        assertEquals(sourceVideo.toInt(), same.videoBitrate)
        val ratio = same.estimatedBytes.toDouble() / 6_700_000
        assertTrue("estimate ${same.estimatedBytes} vs 6.7 MB", ratio in 0.95..1.05)
        assertTrue(same.bitrateNote, same.bitrateNote.startsWith("Auto: matches \"tt\""))
        // Scaled by (pixels)^0.75 and (fps)^0.5.
        val k4 = ExportPlanner.plan(project, t, ExportOptions(ExportResolution.P2160, FrameRate.FPS_30, ExportQuality.AUTO), media).getOrThrow()
        assertEquals((sourceVideo * 4.0.pow(0.75)).toLong().toDouble(), k4.videoBitrate.toDouble(), 2.0)
        val fps60 = ExportPlanner.plan(project, t, ExportOptions(ExportResolution.P1080, FrameRate.FPS_60, ExportQuality.AUTO), media).getOrThrow()
        assertEquals(sourceVideo * 2.0.pow(0.5), fps60.videoBitrate.toDouble(), 2.0)
        // Clamped: a 100 Mbps 4K source exported at 720p30 stops at the High 720p row.
        val heavy = mapOf("tt" to video("tt", 3840, 2160, 30.0, 100_000_000))
        val capped = ExportPlanner.plan(project, t, ExportOptions(ExportResolution.P720, FrameRate.FPS_30, ExportQuality.AUTO), heavy).getOrThrow()
        assertEquals(12_000_000, capped.videoBitrate)
        // …and a tiny 200 kbps source doesn't go below 0.01 bit per pixel.
        val tiny = mapOf("tt" to video("tt", 1080, 1920, 30.0, 200_000))
        val floor = ExportPlanner.plan(project, t, ExportOptions(ExportResolution.P1080, FrameRate.FPS_30, ExportQuality.AUTO), tiny).getOrThrow()
        assertEquals(622_080, floor.videoBitrate) // 0.01 × 1080 × 1920 × 30
    }

    private fun encoder(name: String, hw: Boolean, max: Int, size: Resolution, maxFps: Double = 960.0, rate: FrameRate = FrameRate.FPS_30): EncoderCandidate {
        val sizeOk = size.width <= max && size.height <= max
        return EncoderCandidate(name, hw, max, max, sizeOk, sizeOk && rate.approximateFps <= maxFps)
    }

    private fun timeline(clips: List<Pair<String, ClipKind>>, endUs: Long = 4_000_000): Timeline =
        Timeline(listOf(Track("t1", TrackKind.VIDEO, "Video 1", clips.mapIndexed { i, (id, kind) ->
            val start = i * endUs / clips.size
            val end = (i + 1) * endUs / clips.size
            if (kind == ClipKind.IMAGE) Clip("c$i", id, kind, start, end) else Clip("c$i", id, kind, start, end, 0, 60_000_000)
        })))

    private fun video(id: String, w: Int, h: Int, fps: Double?, bitrate: Int?, sizeBytes: Long = 1_000_000, durationUs: Long = 60_000_000) =
        MediaItem(id, "content://$id", id, MediaType.VIDEO,
            MediaMetadata(container = "MP4", videoCodec = "H.264", audioCodec = "AAC", durationUs = durationUs, width = w, height = h,
                frameRate = fps, bitrate = bitrate, sizeBytes = sizeBytes),
            Fingerprint(sizeBytes, durationUs, "a", "b"), 0)

    private fun photo(id: String, w: Int, h: Int) =
        MediaItem(id, "content://$id", id, MediaType.IMAGE, MediaMetadata(container = "JPEG", width = w, height = h, sizeBytes = 1), Fingerprint(1, null, "a", "b"), 0)
}
