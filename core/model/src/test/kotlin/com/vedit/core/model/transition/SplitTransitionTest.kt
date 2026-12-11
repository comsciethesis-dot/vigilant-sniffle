package com.vedit.core.model.transition

import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** FX-08: a transition on a cut inside one continuous video (a split) still shows two different pictures. */
class SplitTransitionTest {
    private fun video(id: String, media: String, start: Long, end: Long, sourceIn: Long, speed: Int = 100) =
        Clip(id, media, ClipKind.VIDEO, start, end, sourceInUs = sourceIn, sourceDurationUs = 20_000_000, speedPercent = speed)

    // One 10 s video split at 5 s: the second half starts in the source exactly where the first ends.
    private val a = video("a", "m1", 0, 5_000_000, 0)
    private val b = video("b", "m1", 5_000_000, 10_000_000, 5_000_000)
    private val tr = Transition("a", "b", "clock_wipe", 2_000_000, Easing.LINEAR)
    private val p = PlacedTransition(tr, a, b)

    @Test fun aSplitIsContinuousButOtherCutsAreNot() {
        assertTrue(Transitions.continuous(p))
        assertFalse("another video", Transitions.continuous(PlacedTransition(tr, a, b.copy(mediaId = "m2"))))
        assertFalse("a trimmed gap in the source", Transitions.continuous(PlacedTransition(tr, a, b.copy(sourceInUs = 5_400_000))))
        assertFalse("a different speed", Transitions.continuous(PlacedTransition(tr, a, b.copy(speedPercent = 200))))
        assertFalse("a photo", Transitions.continuous(PlacedTransition(tr, a, b.copy(kind = ClipKind.IMAGE))))
        val fast = video("a", "m1", 0, 5_000_000, 0, speed = 200)
        assertTrue("same speed, source end at 10 s", Transitions.continuous(PlacedTransition(tr, fast, video("b", "m1", 5_000_000, 8_000_000, 10_000_000, speed = 200))))
    }

    @Test fun eachSidePlaysItsOwnFramesAtHalfSpeedWithNoJump() {
        // Span 4 s to 6 s. Before it, both sides are their normal selves; the outgoing side starts at its normal frame.
        assertEquals(a.sourceTimeAt(4_000_000), Transitions.sideSourceUs(p, a, 4_000_000))
        assertEquals(4_500_000, Transitions.sideSourceUs(p, a, 5_000_000))
        assertTrue("ends on its own last frame", Transitions.sideSourceUs(p, a, 5_999_999) < 5_000_000)
        // The incoming side starts on its own first frame and reaches its normal frame as the span ends.
        assertEquals(5_000_000, Transitions.sideSourceUs(p, b, 4_000_000))
        assertEquals(5_500_000, Transitions.sideSourceUs(p, b, 5_000_000))
        assertEquals(b.sourceTimeAt(6_000_000), Transitions.sideSourceUs(p, b, 6_000_000))
        // The two pictures are always half the length apart, never the same frame.
        for (x in 4_000_000L until 6_000_000L step 100_000L) {
            val gap = Transitions.sideSourceUs(p, b, x) - Transitions.sideSourceUs(p, a, x)
            assertEquals(1_000_000, gap)
        }
        assertEquals(0L to 0L, Transitions.held(p))
    }

    @Test fun differentVideosKeepFootagePastTheirEdges() {
        val other = PlacedTransition(tr, a, video("b", "m2", 5_000_000, 10_000_000, 3_000_000))
        assertEquals(5_500_000, Transitions.sideSourceUs(other, a, 5_500_000))
        assertEquals(2_500_000, Transitions.sideSourceUs(other, other.to, 4_500_000))
        assertNotEquals(Transitions.sideSourceUs(other, a, 5_000_000), Transitions.sideSourceUs(other, other.to, 5_000_000))
    }

    @Test fun theSoundOfASplitRunsOnUnbroken() {
        val sa = Clip("sa", "m1", ClipKind.AUDIO, 0, 5_000_000, sourceDurationUs = 20_000_000, linkId = "L1")
        val sb = Clip("sb", "m1", ClipKind.AUDIO, 5_000_000, 10_000_000, sourceInUs = 5_000_000, sourceDurationUs = 20_000_000, linkId = "L2")
        val t = Timeline(
            listOf(
                Track("v", TrackKind.VIDEO, "Video 1", listOf(a.copy(linkId = "L1"), b.copy(linkId = "L2")), transitions = listOf(tr)),
                Track("s", TrackKind.AUDIO, "Audio 1", listOf(sa, sb)),
            ),
        )
        assertSame(t, TransitionAudio.apply(t))
    }
}
