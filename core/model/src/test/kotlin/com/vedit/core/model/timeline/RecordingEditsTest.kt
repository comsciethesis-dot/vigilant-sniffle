package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AUD-07: where a voiceover take lands, and the one edit that adds it. */
class RecordingEditsTest {
    private val fm = FrameMath(FrameRate(30000, 1001))

    @Test fun theTakeStartsOnTheFirstFrameAtOrAfterItsFirstSampleAndReadsFromThere() {
        val playhead = fm.timeOf(120)
        val first = playhead + 47_000 // the first sample was heard 47 ms after the playhead
        val p = RecordingEdits.place(fm, playhead, first, 48_000 * 3, 48_000)!!
        assertEquals(fm.timeOf(fm.frameOf(first) + 1), p.startUs)
        assertEquals(p.startUs - first, p.sourceInUs)
        assertTrue(p.sourceInUs in 0 until fm.timeOf(1) + 1)
        assertTrue("never past the file's end", p.sourceInUs + fm.maxSpanUs(fm.framesBetween(p.startUs, p.endUs)) <= 3_000_000)
        assertTrue(fm.isBoundary(p.endUs))
    }

    @Test fun aFirstSampleBeforeThePlayheadIsTrimmedOff() {
        val playhead = fm.timeOf(30)
        val p = RecordingEdits.place(fm, playhead, playhead - 20_000, 48_000, 48_000)!!
        assertEquals(playhead, p.startUs)
        assertEquals(20_000L, p.sourceInUs)
    }

    @Test fun withoutTimestampsItStartsAtThePlayheadAndTooShortIsNothing() {
        // One second from frame 10 at 29.97 fps ends inside frame 39: the clip keeps whole frames only.
        assertEquals(RecordingEdits.Placement(fm.timeOf(10), 0, fm.timeOf(39) - fm.timeOf(10)), RecordingEdits.place(fm, fm.timeOf(10), null, 48_000, 48_000))
        assertNull(RecordingEdits.place(fm, 0, null, 1_000, 48_000))
    }

    @Test fun itGrowsOnAFreeAudioTrackOrANewOne() {
        var t = Timeline()
        t = (ClipPlacement.addMedia(t, fm, MediaSource("v", MediaType.VIDEO, 10_000_000, true), 0) as EditResult.Applied).timeline
        val sound = t.tracksOf(TrackKind.AUDIO).single()
        assertNull("the video's sound is on the only audio track", RecordingEdits.trackFor(t, fm.timeOf(30)))
        val p = RecordingEdits.place(fm, fm.timeOf(30), null, 96_000, 48_000)!!
        val r = RecordingEdits.add(t, "rec", 2_000_000, p, null) as EditResult.Applied
        val added = r.timeline.clip(r.selection!!.single())!!
        assertEquals(ClipKind.AUDIO, added.kind)
        assertEquals(p.startUs, added.startUs); assertEquals(p.endUs, added.endUs); assertEquals(2_000_000L, added.sourceDurationUs)
        val track = r.timeline.trackOf(added.id)!!
        assertTrue("a new track below", track.id != sound.id && r.timeline.tracks.last().id == track.id)
        // After the video's end, the sound track is free.
        assertEquals(sound.id, RecordingEdits.trackFor(t, 10_000_000))
        val later = RecordingEdits.place(fm, 10_000_000, null, 48_000, 48_000)!!
        val r2 = RecordingEdits.add(t, "rec", 1_000_000, later, sound.id) as EditResult.Applied
        assertEquals(sound.id, r2.timeline.trackOf(r2.selection!!.single())!!.id)
    }
}
