package com.vedit.feature.editor.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MarkerEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal val fm25 = FrameMath(FrameRate.FPS_25)

internal fun EditResult.ok(): Timeline = (this as? EditResult.Applied)?.timeline ?: error("refused: ${(this as EditResult.Rejected).reason}")

/** A 10 s video with sound at 0 s (linked video + audio clips) and a 5 s photo at 20 s. */
internal fun sample(): Timeline {
    var t = ClipPlacement.addMedia(Timeline(), fm25, MediaSource("v", MediaType.VIDEO, 10_000_000, hasAudio = true), 0).ok()
    t = ClipPlacement.addMedia(t, fm25, MediaSource("p", MediaType.IMAGE, null, hasAudio = false), 20_000_000).ok()
    return t
}

class TimelineGeometryTest {

    @Test fun axisRoundTripsAroundThePlayhead() {
        val axis = TimeAxis(playheadUs = 5_000_000, pxPerSecond = 100.0, centerX = 500f)
        assertEquals(500f, axis.x(5_000_000), 0f)
        assertEquals(600f, axis.x(6_000_000), 1e-3f)
        assertEquals(0f, axis.x(0), 1e-3f)
        assertEquals(6_000_000L, axis.time(600f))
        assertEquals(250_000L, axis.durationOf(25f))
        assertEquals(0L..10_000_000L, axis.visible(1000f))
        // Ten hours at a fine zoom still converts exactly enough to land on the same frame.
        val far = TimeAxis(36_000_000_000, 4_000.0, 1200f)
        val t = fm25.timeOf(899_999)
        assertEquals(fm25.frameOf(t), fm25.frameOf(far.time(far.x(t))))
    }

    @Test fun zoomIsClampedToSensibleLimits() {
        assertEquals(Zoom.MIN_DP_PER_SECOND, Zoom.clamp(0.0, fm25), 0.0)
        assertEquals(25 * Zoom.MAX_DP_PER_FRAME, Zoom.clamp(1e9, fm25), 1e-9)
        assertEquals(60.0, Zoom.clamp(60.0, fm25), 0.0)
    }

    @Test fun rowsStackVideoThenAudio() {
        val rows = TrackRows(sample(), videoHeight = 60f, audioHeight = 50f)
        assertEquals(listOf(TrackKind.VIDEO, TrackKind.AUDIO), rows.rows.map { it.kind })
        assertEquals(110f, rows.contentHeight, 0f)
        assertEquals(rows.rows[1], rows.rowAt(60f))
        assertEquals(null, rows.rowAt(110f))
    }

    @Test fun hitTestingFindsClipsHandlesRulerAndMarkers() {
        var t = sample()
        t = MarkerEdits.addMarker(t, fm25, 15_000_000, "m").ok()
        val axis = TimeAxis(10_000_000, 50.0, 500f) // 0 s at x=0, 10 s at 500, 20 s at 1000
        val rows = TrackRows(t, 60f, 50f)
        val tester = TimelineHitTester(t, axis, rows, rulerHeight = 30f, scrollY = 0f, handleWidth = 24f, markerSlop = 20f)
        val video = t.tracks[0].clips.first()
        val audio = t.tracks[1].clips.single()
        assertEquals(Hit.OnClip(t.tracks[0].id, video.id, ClipZone.BODY), tester.hit(10f, 40f, emptySet()))
        assertEquals(Hit.OnClip(t.tracks[0].id, video.id, ClipZone.HEAD), tester.hit(10f, 40f, setOf(video.id)))
        assertEquals(Hit.OnClip(t.tracks[0].id, video.id, ClipZone.TAIL), tester.hit(495f, 40f, setOf(video.id)))
        assertEquals(Hit.OnClip(t.tracks[0].id, video.id, ClipZone.TAIL), tester.hit(508f, 40f, setOf(video.id))) // just outside
        assertEquals(Hit.OnTrack(t.tracks[0].id), tester.hit(508f, 40f, emptySet()))
        assertEquals(Hit.OnClip(t.tracks[1].id, audio.id, ClipZone.BODY), tester.hit(250f, 100f, setOf(video.id)))
        assertEquals(Hit.OnMarker(t.markers.single().id), tester.hit(760f, 10f, emptySet()))
        assertEquals(Hit.OnRuler, tester.hit(300f, 10f, emptySet()))
        assertEquals(Hit.Nothing, tester.hit(300f, 200f, emptySet()))
        // Scrolled down by one video row: the audio track is now right under the ruler.
        val scrolled = TimelineHitTester(t, axis, rows, 30f, scrollY = 60f, handleWidth = 24f, markerSlop = 20f)
        assertEquals(Hit.OnClip(t.tracks[1].id, audio.id, ClipZone.BODY), scrolled.hit(250f, 40f, emptySet()))
    }

    @Test fun handlesOfShortClipsLeaveRoomForTheBody() {
        val t = sample()
        val axis = TimeAxis(0, 3.0, 0f) // the 10 s clip is 30 px wide
        val tester = TimelineHitTester(t, axis, TrackRows(t, 60f, 50f), 0f, 0f, 24f, 0f)
        val id = t.tracks[0].clips.first().id
        assertEquals(ClipZone.BODY, (tester.hit(15f, 10f, setOf(id)) as Hit.OnClip).zone)
        assertEquals(ClipZone.HEAD, (tester.hit(5f, 10f, setOf(id)) as Hit.OnClip).zone)
        assertEquals(ClipZone.TAIL, (tester.hit(25f, 10f, setOf(id)) as Hit.OnClip).zone)
    }

    @Test fun rulerUsesFramesWhenZoomedInAndSecondsWhenZoomedOut() {
        assertEquals(RulerScale(1, null), RulerScale.choose(fm25, 25 * 80.0, 60f))
        assertEquals(RulerScale(5, null), RulerScale.choose(fm25, 25 * 15.0, 60f))
        assertEquals(RulerScale(null, 1), RulerScale.choose(fm25, 80.0, 60f))
        assertEquals(RulerScale(null, 5), RulerScale.choose(fm25, 20.0, 60f))
        assertEquals(RulerScale(null, 7200), RulerScale.choose(fm25, 0.001, 60f))
    }

    @Test fun rulerTicksLandOnFrameBoundariesAndLabelsAreReadable() {
        val ntsc = FrameMath(FrameRate.FPS_29_97)
        val ticks = RulerScale(5, null).ticks(ntsc, 0, 1_000_000)
        assertEquals(listOf(0L, 5L, 10L, 15L, 20L, 25L).map { ntsc.timeOf(it) }, ticks)
        assertTrue(ticks.all { ntsc.isBoundary(it) })
        assertEquals(listOf(0L, 2_000_000L, 4_000_000L), RulerScale(null, 2).ticks(fm25, -500_000, 5_000_000))
        assertEquals("0:05", RulerScale(null, 1).label(fm25, 5_000_000))
        assertEquals("12:05", RulerScale(null, 1).label(fm25, 725_000_000))
        assertEquals("1:00:05", RulerScale(null, 5).label(fm25, 3_605_000_000))
        assertEquals("0:01:12", RulerScale(2, null).label(fm25, fm25.timeOf(37)))
    }
}
