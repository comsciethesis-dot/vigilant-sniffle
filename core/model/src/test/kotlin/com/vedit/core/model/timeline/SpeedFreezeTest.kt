package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** VID-09 speed and VID-10 freeze frame (acceptance criteria 3 and 4). */
class SpeedFreezeTest {
    private fun speedUp(t: Timeline, percent: Int, keepPitch: Boolean = true): Timeline {
        val v = t.clipsOn("Video 1").first()
        return SpeedEdits.setSpeed(t, fm25, v.id, percent, keepPitch).ok().valid()
    }

    @Test fun lengthOnTheTimelineFollowsTheSpeed() {
        val base = Timeline().add(videoWithSound("v1", 8), 0) // 200 frames at 25 fps
        for ((percent, frames) in listOf(25 to 800L, 50 to 400L, 200 to 100L, 400 to 50L, 100 to 200L)) {
            val t = speedUp(base, percent)
            assertSpans(t, "Video 1", 0L to frames)
            assertSpans(t, "Audio 1", 0L to frames) // linked sound changes with it
            assertEquals(percent, t.clipsOn("Audio 1").single().speedPercent)
        }
    }

    @Test fun sourceTimeMapsAtEachSpeed() {
        for (percent in listOf(25, 50, 200, 400)) {
            val t = speedUp(Timeline().add(videoWithSound("v1", 40), 0), percent)
            val v = t.clipsOn("Video 1").single()
            val a = t.clipsOn("Audio 1").single()
            for (frame in listOf(0L, 1L, 25L, 99L, 133L)) {
                val at = f(frame)
                val expected = at * percent / 100
                assertEquals("$percent% frame $frame", expected, v.sourceTimeAt(at))
                assertEquals("linked sound in sync at $percent%", v.sourceTimeAt(at), a.sourceTimeAt(at))
            }
            // The last frame never reads past the 40 s source.
            assertTrue(v.sourceTimeAt(v.endUs - 1) < 40_000_000)
        }
    }

    @Test fun speedKeepsTheShownSourceAndChainsBackExactly() {
        var t = Timeline().add(videoWithSound("v1", 10), 0)
        val v = t.clipsOn("Video 1").single()
        t = ClipEdits.split(t, fm25, f(50), listOf(v.id)).ok()
        val right = t.clipsOn("Video 1").last()
        val source = right.sourceInUs
        t = SpeedEdits.setSpeed(t, fm25, right.id, 200, true).ok().valid()
        val fast = t.clip(right.id)!!
        assertEquals(source, fast.sourceInUs)
        assertEquals(100L, fm25.frames(fast)) // 200 frames at 2x
        t = SpeedEdits.setSpeed(t, fm25, right.id, 100, true).ok().valid()
        assertEquals(200L, fm25.frames(t.clip(right.id)!!))
    }

    @Test fun laterClipsOnTheTrackMoveWithTheChange() {
        var t = Timeline().add(videoWithSound("v1", 4), 0).add(videoWithSound("v2", 4), 150) // 0–100, 150–250
        t = speedUp(t, 50) // first clip 0–200: the second moves by 100 frames, with its sound
        assertSpans(t, "Video 1", 0L to 200L, 250L to 350L)
        assertSpans(t, "Audio 1", 0L to 200L, 250L to 350L)
        t = speedUp(t, 400) // first clip 0–25
        assertSpans(t, "Video 1", 0L to 25L, 75L to 175L)
    }

    @Test fun slowingDownStopsAtTheEndOfTheSource() {
        var t = Timeline().add(videoWithSound("v1", 10), 0)
        val v = t.clipsOn("Video 1").single()
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(100)).ok() // 4 s of a 10 s file, from 0
        t = speedUp(t, 25) // 4 s of source at 0.25x is 16 s
        assertSpans(t, "Video 1", 0L to 400L)
        // Trimming out is limited by the source at this speed: 10 s at 0.25x = 40 s = 1000 frames.
        t = TrimEdits.trim(t, fm25, v.id, ClipEdge.TAIL, f(5000)).ok().valid()
        assertSpans(t, "Video 1", 0L to 1000L)
    }

    @Test fun photosFreezeFramesAndBadSpeedsAreRefused() {
        val t = Timeline().add(photo(), 0)
        assertTrue(SpeedEdits.setSpeed(t, fm25, t.clipsOn("Video 1").single().id, 200, true).refusal().contains("Photos"))
        val v = Timeline().add(silentVideo(), 0)
        assertTrue(SpeedEdits.setSpeed(v, fm25, v.clipsOn("Video 1").single().id, 500, true).refusal().contains("between"))
    }

    @Test fun keepPitchIsStoredOnTheClipAndItsSound() {
        val t = speedUp(Timeline().add(videoWithSound("v1", 4), 0), 200, keepPitch = false)
        assertTrue(t.allClips().all { !it.second.keepPitch })
        val back = SpeedEdits.setKeepPitch(t, t.clipsOn("Audio 1").single().id, true).ok()
        assertTrue(back.allClips().all { it.second.keepPitch })
    }

    // ---- Freeze frame (VID-10) ----------------------------------------------------------------

    @Test fun freezeSplitsInsertsAThreeSecondStillAndMovesTheRest() {
        var t = Timeline().add(videoWithSound("v1", 8), 0) // 0–200
        val v = t.clipsOn("Video 1").single()
        val r = SpeedEdits.freeze(t, fm25, v.id, f(80) + 7).applied() // inside frame 80
        t = r.timeline.valid()
        assertSpans(t, "Video 1", 0L to 80L, 80L to 155L, 155L to 275L)
        assertSpans(t, "Audio 1", 0L to 80L, 155L to 275L) // the still has no sound; the rest stays in sync
        val still = t.clipsOn("Video 1")[1]
        assertTrue(still.frozen)
        assertEquals(setOf(still.id), r.selection)
        assertEquals(f(80), still.sourceInUs) // the frame under the playhead
        assertEquals(still.sourceInUs, still.sourceTimeAt(still.startUs))
        assertEquals(still.sourceInUs, still.sourceTimeAt(still.endUs - 1))
        val after = t.clipsOn("Video 1")[2]
        assertEquals(f(80), after.sourceInUs) // the video carries on from the frozen frame
        assertEquals(after.linkId, t.clipsOn("Audio 1")[1].linkId)
    }

    @Test fun freezeOfASpedUpClipStillsTheRightSourceFrame() {
        var t = speedUp(Timeline().add(videoWithSound("v1", 8), 0), 200) // 0–100 at 2x
        val v = t.clipsOn("Video 1").single()
        t = SpeedEdits.freeze(t, fm25, v.id, f(30)).ok().valid()
        val still = t.clipsOn("Video 1")[1]
        assertEquals(f(30) * 2, still.sourceInUs)
        assertEquals(100, still.speedPercent)
    }

    @Test fun freezeOnTheFirstFrameInsertsBeforeTheClipAndUndoRestoresIt() {
        val before = Timeline().add(silentVideo(), 0).add(photo(), 250)
        var history = UndoHistory(before)
        val v = before.clipsOn("Video 1").first()
        val after = SpeedEdits.freeze(before, fm25, v.id, 0).ok().valid()
        history = history.record(after)
        assertSpans(after, "Video 1", 0L to 75L, 75L to 325L, 325L to 450L)
        history = history.undo()
        assertEquals(before, history.present)
        assertEquals(after, history.redo().present)
    }

    @Test fun freezeIsRefusedOffTheClipAndOnPhotos() {
        val t = Timeline().add(silentVideo(), 0).add(photo(), 300)
        val v = t.clipsOn("Video 1").first()
        assertTrue(SpeedEdits.freeze(t, fm25, v.id, f(260)).refusal().contains("playhead"))
        assertTrue(SpeedEdits.freeze(t, fm25, t.clipsOn("Video 1").last().id, f(310)).refusal().contains("video clips"))
    }

    @Test fun aFreezeFrameCanBeTrimmedLongerThanItsFile() {
        var t = Timeline().add(silentVideo("v2", 2), 0)
        t = SpeedEdits.freeze(t, fm25, t.clipsOn("Video 1").single().id, f(10)).ok()
        val still = t.clipsOn("Video 1")[1]
        t = TrimEdits.trim(t, fm25, still.id, ClipEdge.TAIL, f(2000), ripple = true).ok().valid()
        assertFalse(t.clip(still.id)!!.isMoving)
        assertEquals(1990L, fm25.frames(t.clip(still.id)!!))
    }
}
