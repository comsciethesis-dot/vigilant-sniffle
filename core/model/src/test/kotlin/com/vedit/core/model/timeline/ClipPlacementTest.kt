package com.vedit.core.model.timeline

import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipPlacementTest {

    @Test fun videoWithSoundBecomesLinkedVideoAndAudio() {
        val r = ClipPlacement.addMedia(Timeline(), fm25, videoWithSound("v1", 10), f(10)).applied()
        val t = r.timeline.valid()
        assertEquals(listOf("Video 1", "Audio 1"), t.tracks.map { it.name })
        val v = t.clipsOn("Video 1").single()
        val a = t.clipsOn("Audio 1").single()
        assertEquals(ClipKind.VIDEO, v.kind)
        assertEquals(ClipKind.AUDIO, a.kind)
        assertEquals("v1", a.mediaId)
        assertNotNull(v.linkId)
        assertEquals(v.linkId, a.linkId)
        assertEquals(f(10) to f(260), v.startUs to v.endUs)
        assertEquals(v.startUs to v.endUs, a.startUs to a.endUs)
        assertEquals(setOf(v.id, a.id), r.selection)
    }

    @Test fun silentVideoPhotoAndSongEachGetOneClip() {
        var t = Timeline().add(silentVideo("v2", 4), 0)
        assertEquals(listOf("Video 1"), t.tracks.map { it.name })
        assertNull(t.clipsOn("Video 1").single().linkId)
        t = t.add(photo("p1"), 100)
        val image = t.clipsOn("Video 1").last()
        assertEquals(ClipKind.IMAGE, image.kind)
        assertEquals(f(100) to f(225), image.startUs to image.endUs) // 5 s default
        assertNull(image.sourceDurationUs)
        t = t.add(song("a1", 3), 0)
        assertEquals(ClipKind.AUDIO, t.clipsOn("Audio 1").single().kind)
    }

    @Test fun durationIsWholeFramesThatFitTheSourceWherePlaced() {
        // 10 s at 29.97 fps is 299.7 frames: the clip gets 299 whole frames, wherever it starts.
        val source = MediaSource("v", MediaType.VIDEO, 10_000_000, hasAudio = false)
        for (start in listOf(0L, 1L, 2L, 17L, 1001L)) {
            val t = ClipPlacement.addMedia(Timeline(), fmNtsc, source, fmNtsc.timeOf(start)).ok().valid(fmNtsc)
            val c = t.tracks.single().clips.single()
            assertEquals(start, fmNtsc.frameOf(c.startUs))
            assertTrue(c.durationUs <= source.durationUs!!)
            assertEquals(299L, fmNtsc.frameOf(c.endUs) - fmNtsc.frameOf(c.startUs))
        }
    }

    @Test fun startSnapsToNearestFrame() {
        val t = ClipPlacement.addMedia(Timeline(), fm25, photo(), 1_030_000).ok() // 25.75 frames
        assertEquals(f(26), t.tracks.single().clips.single().startUs)
    }

    @Test fun occupiedSpotGoesToAnotherTrackOrANewOne() {
        var t = Timeline().add(silentVideo("v2", 10), 0)
        t = t.add(photo("p1"), 100) // overlaps the video: new track above it
        assertEquals(listOf("Video 2", "Video 1"), t.tracks.map { it.name })
        assertEquals(1, t.clipsOn("Video 2").size)
        t = t.add(photo("p2"), 300) // fits on the main track after the video
        assertEquals(2, t.clipsOn("Video 1").size)
    }

    @Test fun lockedTracksAreSkipped() {
        var t = Timeline().add(silentVideo("v2", 2), 0)
        val main = t.named("Video 1")
        t = TrackEdits.setLocked(t, main.id, true).ok()
        t = t.add(photo(), 200)
        assertEquals(1, t.clipsOn("Video 1").size)
        assertEquals(1, t.clipsOn("Video 2").size)
    }

    @Test fun tooShortOrUnknownDurationIsRefused() {
        val tiny = MediaSource("x", MediaType.VIDEO, 10_000, hasAudio = false)
        assertTrue(ClipPlacement.addMedia(Timeline(), fm25, tiny, 0).refusal().contains("shorter than one frame"))
        val unknown = MediaSource("y", MediaType.AUDIO, null, hasAudio = true)
        assertTrue(ClipPlacement.addMedia(Timeline(), fm25, unknown, 0).refusal().contains("no known duration"))
    }

    @Test fun duplicatePlacesLinkedCopyAfterSelection() {
        val t = sampleTimeline()
        val video = t.clipsOn("Video 1").first()
        val r = ClipPlacement.duplicate(t, fm25, listOf(video.id)).applied()
        val d = r.timeline.valid()
        // v1's video and sound are copied together; Video 1 is taken at 250–500 by v2, so the copy goes on a new track.
        assertEquals(2, r.selection!!.size)
        val copies = r.selection!!.map { d.clip(it)!! }
        assertTrue(copies.all { it.startUs == f(250) && it.endUs == f(500) })
        assertEquals(1, copies.map { it.linkId }.distinct().size)
        assertNotNull(copies.first().linkId)
        assertNotEquals(video.linkId, copies.first().linkId)
        assertEquals(listOf("Video 2", "Video 1", "Audio 1", "Audio 2"), d.tracks.map { it.name })
        assertSpans(d, "Audio 1", 0L to 250L, 250L to 500L) // the sound fits back on its own track
    }

    @Test fun copyThenPasteAtPlayheadKeepsSpacing() {
        var t = Timeline().add(photo("p1"), 0).add(photo("p2"), 200)
        val items = ClipPlacement.copy(t, t.clipsOn("Video 1").map { it.id })
        t = ClipPlacement.paste(t, fm25, items, f(1000)).ok().valid()
        assertSpans(t, "Video 1", 0L to 125L, 200L to 325L, 1000L to 1125L, 1200L to 1325L)
    }

    @Test fun pasteOntoLockedOrBusyTrackUsesAnotherOne() {
        var t = Timeline().add(photo("p1"), 0)
        val items = ClipPlacement.copy(t, t.clipsOn("Video 1").map { it.id })
        t = ClipPlacement.paste(t, fm25, items, f(50)).ok().valid() // overlaps itself
        assertEquals(1, t.clipsOn("Video 1").size)
        assertEquals(1, t.clipsOn("Video 2").size)
        t = TrackEdits.setLocked(t, t.named("Video 2").id, true).ok()
        t = TrackEdits.setLocked(t, t.named("Video 1").id, true).ok()
        t = ClipPlacement.paste(t, fm25, items, f(500)).ok().valid()
        assertEquals(1, t.clipsOn("Video 3").size)
    }

    @Test fun pasteWithEmptyClipboardIsRefused() {
        assertTrue(ClipPlacement.paste(Timeline(), fm25, emptyList(), 0).refusal().contains("Nothing has been copied"))
    }

    @Test fun sequenceGoesOnTheMainTrackInOrderAsOneEdit() {
        val r = ClipPlacement.addSequence(Timeline(), fm25, listOf(videoWithSound("v1", 4), photo("p1"), silentVideo("v2", 2)), 0).applied()
        val t = r.timeline.valid()
        assertEquals(listOf("Video 1", "Audio 1"), t.tracks.map { it.name })
        assertEquals(listOf("v1", "p1", "v2"), t.clipsOn("Video 1").map { it.mediaId })
        assertSpans(t, "Video 1", 0L to 100L, 100L to 225L, 225L to 275L)
        assertSpans(t, "Audio 1", 0L to 100L)
        assertEquals(t.clipsOn("Video 1")[0].linkId, t.clipsOn("Audio 1")[0].linkId)
        assertEquals(4, r.selection!!.size)
    }

    @Test fun sequenceRefusesWhenAnItemCantBePlaced() {
        val r = ClipPlacement.addSequence(Timeline(), fm25, listOf(photo("p1"), MediaSource("x", MediaType.VIDEO, null, false)), 0)
        assertTrue(r.refusal().contains("no known duration"))
        assertTrue(ClipPlacement.addSequence(Timeline(), fm25, emptyList(), 0) is EditResult.Rejected)
    }
}
