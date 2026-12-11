package com.vedit.engine.export.plan

import com.vedit.core.model.AspectRatio
import com.vedit.core.model.ExportFormat
import com.vedit.core.model.ExportOptions
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportRangeKind
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestone 6 Part B: HEVC bitrates (EXP-08), encoder limits (EXP-10), ranges (EXP-12) and sound alone (EXP-13). */
class ExportPartBTest {
    private val settings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_30)
    private val fm = FrameMath(FrameRate.FPS_30)
    private val timeline = Timeline(listOf(
        Track("v", TrackKind.VIDEO, "Video 1", listOf(
            Clip("a", "m1", ClipKind.IMAGE, 0, 4_000_000),
            Clip("b", "m1", ClipKind.IMAGE, 4_000_000, 10_000_000),
        )),
    ))
    private fun options(
        range: ExportRangeKind = ExportRangeKind.WHOLE,
        format: ExportFormat = ExportFormat.MP4,
        codec: VideoCodec = VideoCodec.H264,
    ) = ExportOptions(ExportResolution.P1080, FrameRate.FPS_30, ExportQuality.STANDARD, codec, format, range)

    @Test fun hevcUsesItsShareOfTheH264Bitrate() {
        val h264 = ExportPlanner.plan(settings, timeline, options()).getOrThrow()
        val hevc = ExportPlanner.plan(settings, timeline, options(codec = VideoCodec.HEVC)).getOrThrow()
        assertEquals(VideoCodec.HEVC, hevc.codec)
        assertEquals((h264.videoBitrate * VideoCodec.HEVC_BITRATE_SHARE).toInt().toDouble(), hevc.videoBitrate.toDouble(), h264.videoBitrate * 0.01)
        assertTrue(hevc.estimatedBytes < h264.estimatedBytes)
    }

    @Test fun inToOutExportsOnlyThatPart() {
        val t = timeline.copy(inUs = 2_000_000, outUs = 5_000_000)
        val p = ExportPlanner.plan(settings, t, options(ExportRangeKind.IN_OUT)).getOrThrow()
        assertEquals(60L, p.startFrame)
        assertEquals(2_000_000L, p.startUs)
        assertEquals(90L, p.frameCount)
        assertEquals(89L, p.lastTimelineFrame)
        assertEquals(3_000_000L, p.durationUs)
        // Output frame 0 shows timeline frame 60, the last shows frame 149.
        assertEquals(fm.timeOf(60), FrameRateConversion.timelineTimeFor(0, fm, fm, p.lastTimelineFrame, p.startFrame))
        assertEquals(fm.timeOf(149), FrameRateConversion.timelineTimeFor(89, fm, fm, p.lastTimelineFrame, p.startFrame))
        // Only an out point: from the start.
        val outOnly = ExportPlanner.plan(settings, timeline.copy(outUs = 1_000_000), options(ExportRangeKind.IN_OUT)).getOrThrow()
        assertEquals(0L, outOnly.startFrame); assertEquals(30L, outOnly.frameCount)
    }

    @Test fun selectionSpansTheSelectedClips() {
        val p = ExportPlanner.plan(settings, timeline, options(ExportRangeKind.SELECTION), selection = listOf("b")).getOrThrow()
        assertEquals(120L, p.startFrame)
        assertEquals(180L, p.frameCount)
        val both = ExportPlanner.plan(settings, timeline, options(ExportRangeKind.SELECTION), selection = setOf("a", "b")).getOrThrow()
        assertEquals(0L, both.startFrame); assertEquals(300L, both.frameCount)
    }

    @Test fun refusedRangesSayWhatToDo() {
        val noMarks = ExportPlanner.plan(settings, timeline, options(ExportRangeKind.IN_OUT)).exceptionOrNull()!!.message!!
        assertTrue(noMarks, noMarks.contains("no in or out points"))
        val nothing = ExportPlanner.plan(settings, timeline, options(ExportRangeKind.SELECTION)).exceptionOrNull()!!.message!!
        assertTrue(nothing, nothing.contains("No clip is selected"))
        val empty = ExportPlanner.plan(settings, timeline.copy(inUs = 3_000_000, outUs = 3_000_000), options(ExportRangeKind.IN_OUT)).exceptionOrNull()!!.message!!
        assertTrue(empty, empty.contains("empty"))
        assertEquals("0:02.00 to 0:05.00 (3.0 s)", ExportRanges.describe(fm, 60, 150))
    }

    @Test fun soundAloneHasNoVideoBitsAndWavIsPcmSized() {
        val m4a = ExportPlanner.plan(settings, timeline, options(format = ExportFormat.M4A)).getOrThrow()
        assertEquals(0, m4a.videoBitrate)
        assertEquals(ExportPlanner.AUDIO_BITRATE, m4a.audioBitrate)
        assertEquals(10_000_000L, m4a.durationUs)
        assertEquals(ExportPlanner.estimateBytes(10_000_000, 0, ExportPlanner.AUDIO_BITRATE), m4a.estimatedBytes)
        val wav = ExportPlanner.plan(settings, timeline, options(format = ExportFormat.WAV)).getOrThrow()
        // 48 kHz × 2 channels × 16 bits for 10 s = 1.92 MB.
        assertEquals(1_920_000L, wav.estimatedBytes)
        assertTrue(ExportFormat.WAV.audioOnly && ExportFormat.M4A.audioOnly && !ExportFormat.MP4.audioOnly)
    }

    @Test fun encoderLimitsAreSaidBeforeExport() {
        val c = listOf(
            EncoderCandidate("c2.mtk.hevc.encoder", true, 3840, 2176, true, true, 60.0),
            EncoderCandidate("c2.android.hevc.encoder", false, 1808, 1808, false, false),
        )
        assertEquals("up to 3840×2176; up to 60 fps at 1920×1080", EncoderChoice.limits(c, "c2.mtk.hevc.encoder", 1920, 1080))
        assertEquals("up to 1808×1808", EncoderChoice.limits(c, "c2.android.hevc.encoder", 1920, 1080))
        assertNull(EncoderChoice.limits(c, "other", 1920, 1080))
        val refused = EncoderChoice.choose(c.drop(1), 1920, 1080, "30", VideoCodec.HEVC) as EncoderDecision.Refuse
        assertTrue(refused.reason, refused.reason.contains("HEVC") && refused.reason.contains("1808×1808"))
        assertEquals(EncoderDecision.Refuse("This device has no HEVC (H.265) encoder."), EncoderChoice.choose(emptyList(), 1920, 1080, "30", VideoCodec.HEVC))
    }
}
