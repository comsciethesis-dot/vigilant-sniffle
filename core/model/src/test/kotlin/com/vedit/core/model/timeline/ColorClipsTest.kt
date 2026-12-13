package com.vedit.core.model.timeline

import com.vedit.core.model.CanvasColor
import com.vedit.core.model.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PRJ-23: a colour is a real clip on the timeline, and media added to the main track goes after it. */
class ColorClipsTest {
    private val orange = CanvasColor.rgb(255, 85, 0)

    private fun colourProject(): Pair<Timeline, String> {
        val r = ColorClips.add(Timeline(), fm25, orange, 0).applied()
        return r.timeline.valid() to r.selection!!.single()
    }

    @Test fun aNewColourClipIsFiveSecondsOnTheMainTrackAndSelected() {
        val (t, id) = colourProject()
        val main = DropEdits.mainTrack(t)!!
        val clip = main.clips.single()
        assertEquals(id, clip.id)
        assertEquals(ClipKind.COLOR, clip.kind)
        assertEquals(orange, clip.color)
        assertEquals("", clip.mediaId)
        assertEquals(0L, clip.startUs)
        assertEquals(f(125), clip.endUs)
    }

    @Test fun mediaAddedAtTheColourGoesAfterItOnTheMainTrack() {
        val (t0, _) = colourProject()
        for (at in listOf(0L, f(60), f(124))) {
            val start = ColorClips.startAfterColor(t0, at)
            assertEquals(f(125), start)
            val t = ClipPlacement.addSequence(t0, fm25, listOf(photo("p1"), videoWithSound("v1", 2)), start).ok().valid()
            val main = DropEdits.mainTrack(t)!!
            assertEquals("one video track: nothing went above the colour", 1, t.tracksOf(TrackKind.VIDEO).size)
            assertEquals(listOf(ClipKind.COLOR, ClipKind.IMAGE, ClipKind.VIDEO), main.clips.map { it.kind })
            assertEquals(f(125), main.clips[1].startUs)
        }
        assertEquals("past the colour, the playhead is used", f(200), ColorClips.startAfterColor(t0, f(200)))
        assertEquals("no timeline, no change", f(7), ColorClips.startAfterColor(Timeline(), f(7)))
    }

    @Test fun aColourClipTrimsStretchesSplitsAndDeletesLikeAPhoto() {
        val (t0, id) = colourProject()
        val longer = TrimEdits.trim(t0, fm25, id, ClipEdge.TAIL, f(1000)).ok().valid()
        assertEquals(f(1000), longer.clip(id)!!.endUs)
        val shorter = TrimEdits.setImageDuration(longer, fm25, id, 2_000_000).ok().valid()
        assertEquals(f(50), shorter.clip(id)!!.endUs)
        val split = ClipEdits.split(shorter, fm25, f(20), listOf(id)).ok().valid()
        assertEquals(2, split.allClips().count { it.second.kind == ClipKind.COLOR && it.second.color == orange })
        val gone = ClipEdits.delete(shorter, listOf(id)).ok().valid()
        assertEquals(0, gone.clipCount)
    }

    @Test fun colourCanBeChangedAndHasNoSpeed() {
        val (t0, id) = colourProject()
        val teal = CanvasColor.rgb(0, 128, 128)
        val t = ColorClips.setColor(t0, listOf(id), teal).ok().valid()
        assertEquals(teal, t.clip(id)!!.color)
        assertTrue(SpeedEdits.setSpeed(t, fm25, id, 200, true).refusal().contains("no speed"))
        val withPhoto = t.add(photo("p1"), 200)
        val photoId = withPhoto.allClips().first { it.second.kind == ClipKind.IMAGE }.second.id
        assertTrue(ColorClips.setColor(withPhoto, listOf(photoId), teal).refusal().contains("colour clip"))
    }

    @Test fun theColourIsDrawnAsAnOpaqueCanvasSizedPicture() {
        val (t, id) = colourProject()
        val picture = ColorClips.pictureOf(t.clip(id)!!, Resolution(1080, 1920))
        assertEquals(1080, picture.metadata.width)
        assertEquals(1920, picture.metadata.height)
        assertEquals(ColorClips.CONTAINER, picture.metadata.container)
        assertEquals("color:#FF5500", picture.id)
        assertNull(picture.metadata.durationUs)
    }

    @Test fun overlaysGoAboveTheColourClip() {
        val (t0, _) = colourProject()
        val t = ClipPlacement.addOverlay(t0, fm25, photo("p1"), f(10)).ok().valid()
        val tracks = t.tracksOf(TrackKind.VIDEO)
        assertEquals(2, tracks.size)
        assertEquals(ClipKind.COLOR, tracks.last().clips.single().kind)
        assertEquals(ClipKind.IMAGE, tracks.first().clips.single().kind)
    }
}
