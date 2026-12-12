package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.ai.SpotPath
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.visual.FitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class FollowEditsTest {
    private val fm = FrameMath(FrameRate(30, 1))

    private fun video(id: String = "v") = Clip(id = id, mediaId = "m", kind = ClipKind.VIDEO, startUs = 0, endUs = 2_000_000, sourceInUs = 1_000_000, sourceDurationUs = 10_000_000)

    private fun line(n: Int, from: Pair<Double, Double>, to: Pair<Double, Double>, sourceFrom: Long = 1_000_000) = SpotPath(
        timesUs = List(n) { sourceFrom + it * 1_000_000L / 30 },
        xs = List(n) { ((from.first + (to.first - from.first) * it / (n - 1)) * 100_000).roundToInt() },
        ys = List(n) { ((from.second + (to.second - from.second) * it / (n - 1)) * 100_000).roundToInt() },
    )

    @Test fun anOverlayKeepsItsDistanceFromTheSpotWithFewKeyframes() {
        val overlay = Clip(id = "o", mediaId = "p", kind = ClipKind.IMAGE, startUs = 0, endUs = 2_000_000, visual = ClipVisual(x = 0.1, y = 0.0, scale = 0.3))
        val t = Timeline(tracks = listOf(Track("t2", TrackKind.VIDEO, "Overlay", listOf(overlay)), Track("t1", TrackKind.VIDEO, "Main", listOf(video()))), nextId = 5)
        val path = line(31, 0.3 to 0.5, 0.6 to 0.4)
        val frame = FollowEdits.Frame(1920, 1080, 1920, 1080)
        val out = (FollowEdits.follow(t, fm, "o", "v", path, frame) as EditResult.Applied).timeline.clip("o")!!
        assertEquals("a straight path needs two keyframes", 2, out.keyframes.size)
        assertEquals(0.1, out.visualAt(0).x, 1e-6)
        assertEquals(0.4, out.visualAt(1_000_000).x, 1e-3)
        assertEquals(-0.1, out.visualAt(1_000_000).y, 1e-3)
        assertEquals(0.3, out.visualAt(1_000_000).scale, 1e-9)
        // Again over the same stretch: refused, its keyframes would be overwritten.
        val again = (FollowEdits.follow(t, fm, "o", "v", path, frame) as EditResult.Applied).timeline
        assertTrue(FollowEdits.follow(again, fm, "o", "v", path, frame) is EditResult.Rejected)
    }

    @Test fun reframePansAWidePictureOnATallCanvasToKeepTheSubjectCentred() {
        val t = Timeline(tracks = listOf(Track("t1", TrackKind.VIDEO, "Main", listOf(video()))), nextId = 5)
        // The subject stands at a quarter of the width, then walks to the middle.
        val n = 10
        val path = SpotPath(List(n) { 1_000_000L + it * 200_000L }, List(n) { if (it < 5) 25_000 else 50_000 }, List(n) { 50_000 }, found = n, looked = n)
        val out = (FollowEdits.reframe(t, fm, "v", path, FollowEdits.Frame(1920, 1080, 1080, 1920)) as EditResult.Applied).timeline.clip("v")!!
        assertEquals(FitMode.FILL, out.visual.fit)
        val wide = 1920.0 * 1920 / 1080
        val atStart = out.visualAt(0).x
        assertTrue("panned right to bring the left subject in: $atStart", atStart > 0.5 && atStart <= (wide - 1080) / 2 / 1080 + 1e-9)
        assertEquals(0.0, out.visualAt(1_999_000).x, 0.08)
        assertTrue(FollowEdits.reframe(Timeline(tracks = listOf(Track("t1", TrackKind.VIDEO, "Main", listOf(video()))), nextId = 5), fm, "v", path, FollowEdits.Frame(1080, 1920, 1080, 1920)) is EditResult.Rejected)
    }

    @Test fun thinningKeepsCorners() {
        val pts = listOf(Triple(0L, 0.0, 0.0), Triple(1L, 0.1, 0.0), Triple(2L, 0.2, 0.0), Triple(3L, 0.2, 0.1), Triple(4L, 0.2, 0.2))
        assertEquals(listOf(0L, 2L, 4L), FollowEdits.thin(pts).map { it.first })
    }
}
