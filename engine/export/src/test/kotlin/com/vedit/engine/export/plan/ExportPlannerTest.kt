package com.vedit.engine.export.plan

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.Resolution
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

/** EXP-05 / DEV-03: the Standard bitrate table, the size estimate and the free-space rule. */
class ExportPlannerTest {
    private fun timeline(endUs: Long) = Timeline(listOf(
        Track("t1", TrackKind.VIDEO, "Video 1", listOf(Clip("c1", "m1", ClipKind.IMAGE, 0, endUs))),
        Track("t2", TrackKind.AUDIO, "Audio 1", listOf(Clip("c2", "m2", ClipKind.AUDIO, 0, endUs / 2, 0, endUs))),
    ))

    @Test fun bitrateTableByResolutionAndFrameRate() {
        assertEquals(8_000_000, ExportPlanner.videoBitrate(Resolution(1280, 720), FrameRate.FPS_30))
        assertEquals(12_000_000, ExportPlanner.videoBitrate(Resolution(1280, 720), FrameRate.FPS_60))
        assertEquals(16_000_000, ExportPlanner.videoBitrate(Resolution(1920, 1080), FrameRate.FPS_29_97))
        assertEquals(16_000_000, ExportPlanner.videoBitrate(Resolution(1080, 1920), FrameRate.FPS_30)) // portrait = same row
        assertEquals(24_000_000, ExportPlanner.videoBitrate(Resolution(1920, 1080), FrameRate.FPS_60))
        // Since Part D other shapes scale by pixel count against the 16:9 frame of their class.
        assertEquals(11_250_000, ExportPlanner.videoBitrate(Resolution(1080, 1350), FrameRate.FPS_25)) // 4:5: 0.703 of 1080p
        assertEquals(21_000_000, ExportPlanner.videoBitrate(Resolution(2520, 1080), FrameRate.FPS_30)) // 21:9: 1.3125 of 1080p
        assertEquals(45_000_000, ExportPlanner.videoBitrate(Resolution(3840, 2160), FrameRate.FPS_24))
        assertEquals(68_000_000, ExportPlanner.videoBitrate(Resolution(2160, 3840), FrameRate.FPS_60))
    }

    @Test fun sizeEstimateIsBitrateTimesDuration() {
        // 16 Mbps + 192 kbps for 60 s = 121.44 MB.
        assertEquals(121_440_000L, ExportPlanner.estimateBytes(60_000_000, 16_000_000, 192_000))
        // Rounded up to the byte.
        assertEquals(1L, ExportPlanner.estimateBytes(1, 1, 0))
        assertEquals(0L, ExportPlanner.estimateBytes(0, 16_000_000, 192_000))
    }

    @Test fun planUsesTheProjectSizeAndAWholeNumberOfFrames() {
        val settings = ProjectSettings.of(com.vedit.core.model.AspectRatio.LANDSCAPE_16_9, 720, FrameRate.FPS_30)
        val plan = ExportPlanner.plan(settings, timeline(10_000_000)).getOrThrow()
        assertEquals(Resolution(1280, 720), plan.resolution)
        assertEquals(300L, plan.frameCount)
        assertEquals(10_000_000L, plan.durationUs)
        assertEquals(8_000_000, plan.videoBitrate)
        assertEquals(ExportPlanner.estimateBytes(10_000_000, 8_000_000, 192_000), plan.estimatedBytes)
        // NTSC: frame count from the rational helper, duration on a frame boundary.
        val ntsc = ExportPlanner.plan(settings.copy(frameRate = FrameRate.FPS_29_97), timeline(10_010_000)).getOrThrow()
        val fm = FrameMath(FrameRate.FPS_29_97)
        assertEquals(fm.frameOf(10_010_000), ntsc.frameCount)
        assertEquals(fm.timeOf(ntsc.frameCount), ntsc.durationUs)
    }

    @Test fun emptyTimelineIsRefused() {
        val r = ExportPlanner.plan(ProjectSettings.DEFAULT, Timeline())
        assertTrue(r.exceptionOrNull()!!.message!!.contains("empty"))
    }

    @Test fun lowStorageIsRefusedWithTheNumbers() {
        val plan = ExportPlanner.plan(ProjectSettings.DEFAULT, timeline(60_000_000)).getOrThrow()
        val need = plan.requiredFreeBytes
        assertEquals((plan.estimatedBytes * 2.2).toLong() + ExportPlanner.RESERVE_BYTES, need)
        assertNull(ExportPlanner.storageProblem(plan, need))
        assertNull(ExportPlanner.storageProblem(plan, 117L * 1024 * 1024 * 1024))
        val msg = ExportPlanner.storageProblem(plan, need - 1)
        assertNotNull(msg)
        assertTrue(msg!!.startsWith("Not enough free space"))
        // Even just the file itself doesn't fit: still refused.
        assertNotNull(ExportPlanner.storageProblem(plan, plan.estimatedBytes))
        assertNotNull(ExportPlanner.storageProblem(plan, 0))
    }

    @Test fun mediaProblemsCountOnlyWhatIsSeenOrHeard() {
        val meta = MediaMetadata(container = "MP4", durationUs = 10_000_000, sizeBytes = 1)
        val media = mapOf(
            "m1" to MediaItem("m1", "content://1", "photo.jpg", MediaType.IMAGE, meta, Fingerprint(1, null, "a", "b"), 0),
            "m2" to MediaItem("m2", "content://2", "song.mp3", MediaType.AUDIO, meta, Fingerprint(1, null, "a", "b"), 0),
        )
        val t = timeline(10_000_000)
        assertTrue(ExportPlanner.mediaProblems(t, media, emptyMap(), emptyMap()).isEmpty())
        val missing = ExportPlanner.mediaProblems(t, media, mapOf("m1" to "the file can't be read"), emptyMap())
        assertEquals(listOf("\"photo.jpg\" on Video 1: the file can't be read"), missing)
        // A muted audio track doesn't count; an unknown media id always does.
        val muted = t.copy(tracks = listOf(t.tracks[0], t.tracks[1].copy(muted = true)))
        assertTrue(ExportPlanner.mediaProblems(muted, media, emptyMap(), mapOf("m2" to "no decoder")).isEmpty())
        assertEquals(1, ExportPlanner.mediaProblems(t, media - "m1", emptyMap(), emptyMap()).size)
    }
}
