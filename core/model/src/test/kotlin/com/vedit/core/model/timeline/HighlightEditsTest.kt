package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightEditsTest {
    private val fm = FrameMath(FrameRate(30, 1))

    /** A 8 s clip at 1 s showing source 2..10 s, its linked sound, and a later clip that should close up. */
    private fun timeline(): Timeline {
        val video = Clip(id = "v", mediaId = "m", kind = ClipKind.VIDEO, startUs = 1_000_000, endUs = 9_000_000, sourceInUs = 2_000_000, sourceDurationUs = 20_000_000, linkId = "L")
        val sound = video.copy(id = "a", kind = ClipKind.AUDIO)
        val after = Clip(id = "w", mediaId = "m", kind = ClipKind.VIDEO, startUs = 9_000_000, endUs = 10_000_000, sourceInUs = 0, sourceDurationUs = 20_000_000)
        return Timeline(
            tracks = listOf(
                Track(id = "t1", kind = TrackKind.VIDEO, name = "Video", clips = listOf(video, after)),
                Track(id = "t2", kind = TrackKind.AUDIO, name = "Audio", clips = listOf(sound)),
            ),
            nextId = 10,
        )
    }

    @Test fun keepsOnlyTheHighlightsBackToBack() {
        // Source 3..5 s and 7.5..9.5 s: timeline 2..4 s and 6.5..8.5 s.
        val out = (HighlightEdits.keep(timeline(), fm, "v", listOf(3_000_000L to 5_000_000L, 7_500_000L to 9_500_000L)) as EditResult.Applied).timeline
        val videos = out.tracks[0].clips
        assertEquals(listOf(1_000_000L, 3_000_000L, 5_000_000L), videos.map { it.startUs })
        assertEquals(listOf(3_000_000L, 7_500_000L, 0L), videos.map { it.sourceInUs })
        assertEquals(listOf(3_000_000L, 5_000_000L, 6_000_000L), videos.map { it.endUs })
        assertEquals("the sound follows", listOf(3_000_000L, 7_500_000L), out.tracks[1].clips.map { it.sourceInUs })
        assertTrue(TimelineValidator.problems(out, fm).isEmpty())
    }

    @Test fun marksAndRefuses() {
        val t = timeline()
        val out = (HighlightEdits.mark(t, fm, "v", listOf(3_000_000L to 5_000_000L)) as EditResult.Applied).timeline
        assertEquals(listOf(2_000_000L), out.markers.map { it.timeUs })
        assertTrue(HighlightEdits.keep(t, fm, "v", listOf(30_000_000L to 31_000_000L)) is EditResult.Rejected)
        assertTrue(HighlightEdits.keep(t, fm, "v", listOf(0L to 20_000_000L)) is EditResult.Rejected)
    }
}
