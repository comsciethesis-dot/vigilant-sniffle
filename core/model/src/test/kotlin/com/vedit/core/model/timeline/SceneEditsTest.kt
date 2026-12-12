package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneEditsTest {
    private val fm = FrameMath(FrameRate(30, 1))

    private fun timeline(): Timeline {
        val video = Clip(id = "v", mediaId = "m", kind = ClipKind.VIDEO, startUs = 1_000_000, endUs = 9_000_000, sourceInUs = 2_000_000, sourceDurationUs = 20_000_000, linkId = "L")
        val sound = video.copy(id = "a", kind = ClipKind.AUDIO)
        return Timeline(
            tracks = listOf(
                Track(id = "t1", kind = TrackKind.VIDEO, name = "Video", clips = listOf(video)),
                Track(id = "t2", kind = TrackKind.AUDIO, name = "Audio", clips = listOf(sound)),
            ),
            nextId = 10,
        )
    }

    @Test fun splitsTheClipAndItsSoundAtEveryCutItShows() {
        val t = timeline()
        // Source 2 s is the clip's first frame (no split), 4 s and 7.5 s are inside, 30 s is outside.
        val cuts = listOf(2_000_000L, 4_000_000L, 7_500_000L, 30_000_000L)
        assertEquals(listOf(3_000_000L, 6_500_000L), SceneEdits.splitPoints(t, fm, "v", cuts))
        val out = (SceneEdits.split(t, fm, "v", cuts) as EditResult.Applied).timeline
        val videos = out.tracks[0].clips
        assertEquals(listOf(1_000_000L, 3_000_000L, 6_500_000L), videos.map { it.startUs })
        assertEquals(listOf(2_000_000L, 4_000_000L, 7_500_000L), videos.map { it.sourceInUs })
        assertEquals(3, out.tracks[1].clips.size)
        assertEquals("v", videos.first().id)
    }

    @Test fun marksScenesAndRefusesWhenNoneInside() {
        val t = timeline()
        val out = (SceneEdits.mark(t, fm, "v", listOf(4_000_000L)) as EditResult.Applied).timeline
        assertEquals(listOf(3_000_000L), out.markers.map { it.timeUs })
        assertEquals(SceneEdits.SCENE_LABEL, out.markers.single().label)
        assertTrue(SceneEdits.split(t, fm, "v", listOf(50_000_000L)) is EditResult.Rejected)
        assertTrue(SceneEdits.mark(t, fm, "v", emptyList()) is EditResult.Rejected)
    }
}
