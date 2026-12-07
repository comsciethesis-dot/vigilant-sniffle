package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class UndoHistoryTest {

    @Test fun undoRedoBasics() {
        val a = Timeline()
        val b = TrackEdits.add(a, TrackKind.VIDEO).ok()
        val c = TrackEdits.add(b, TrackKind.AUDIO).ok()
        var h = UndoHistory(a).record(b).record(c)
        assertTrue(h.canUndo)
        assertFalse(h.canRedo)
        h = h.undo()
        assertEquals(b, h.present)
        h = h.undo()
        assertEquals(a, h.present)
        assertFalse(h.canUndo)
        assertSame(h, h.undo())
        h = h.redo().redo()
        assertEquals(c, h.present)
        assertSame(h, h.redo())
        // A new edit after undo drops the redo branch.
        h = h.undo().record(TrackEdits.add(b, TrackKind.VIDEO).ok())
        assertFalse(h.canRedo)
        // Recording an unchanged timeline is not an edit.
        assertSame(h, h.record(h.present))
    }

    @Test fun historyIsBoundedToTheLimit() {
        val timelines = generateSequence(Timeline()) { TrackEdits.add(it, TrackKind.AUDIO).ok() }.take(260).toList()
        var h = UndoHistory(timelines[0])
        timelines.drop(1).forEach { h = h.record(it) }
        assertEquals(UndoHistory.DEFAULT_LIMIT, h.past.size)
        repeat(1000) { h = h.undo() }
        assertEquals(timelines[259 - UndoHistory.DEFAULT_LIMIT], h.present)
    }

    /**
     * Acceptance criterion 5: after 500 random edits, undoing all of them returns exactly the starting
     * timeline, and redoing all of them returns exactly the final one. Every intermediate timeline must
     * satisfy the invariants, and no edit may move linked clips apart (TL-25).
     */
    @Test fun fiveHundredRandomEditsUndoAndRedoExactly() {
        for (seed in listOf(1L, 7L, 42L)) {
            val random = Random(seed)
            val start = sampleTimeline()
            var history = UndoHistory(start, limit = 1000)
            val states = mutableListOf(start)
            var attempts = 0
            while (states.size <= 500) {
                attempts++
                check(attempts < 50_000) { "random edits kept being refused (seed $seed)" }
                val (name, result) = randomEdit(history.present, random, fm25)
                if (result is EditResult.Applied && result.timeline != history.present) {
                    val problems = TimelineValidator.problems(result.timeline, fm25)
                    assertTrue("seed $seed edit ${states.size} ($name) broke invariants: $problems", problems.isEmpty())
                    val drift = linkDrift(history.present, result.timeline)
                    assertTrue("seed $seed edit ${states.size} ($name): $drift", drift == null)
                    history = history.record(result.timeline)
                    states += result.timeline
                }
            }
            val final = history.present
            assertEquals(500, history.past.size)
            for (i in 499 downTo 0) {
                history = history.undo()
                assertEquals("seed $seed undo to state $i", states[i], history.present)
            }
            assertEquals(start, history.present)
            assertFalse(history.canUndo)
            repeat(500) { history = history.redo() }
            assertEquals(final, history.present)
            assertFalse(history.canRedo)
        }
    }

    /** Linked clips move together: within a link, every clip that existed before moved by the same amount. */
    private fun linkDrift(before: Timeline, after: Timeline): String? {
        val old = before.allClips().associate { it.second.id to it.second }
        after.allClips().map { it.second }.filter { it.linkId != null && it.id in old }.groupBy { it.linkId }.forEach { (link, members) ->
            val deltas = members.map { it.startUs - old.getValue(it.id).startUs }.toSet()
            if (deltas.size > 1) return "link $link moved by different amounts $deltas"
        }
        return null
    }

    private fun randomEdit(t: Timeline, r: Random, fm: FrameMath): Pair<String, EditResult> {
        val clips = t.allClips().map { it.second }.toList()
        val clip = clips.randomOrNull(r)
        val track = t.tracks.randomOrNull(r)
        val at = fm.timeOf(r.nextLong(0, 1500))
        val op = r.nextInt(17)
        return OPS[op] to when (op) {
            0 -> ClipPlacement.addMedia(t, fm, listOf(videoWithSound("v${r.nextInt(3)}", r.nextLong(1, 20)), photo("p"), song("s", r.nextLong(1, 40)), silentVideo()).random(r), at)
            1 -> if (clip == null) rejected("") else ClipEdits.move(t, fm, listOf(clip.id), clip.id, at, t.tracksOf(clip.kind.trackKind).randomOrNull(r)?.id)
            2 -> ClipEdits.split(t, fm, at, if (clip != null && r.nextBoolean()) listOf(clip.id) else emptyList())
            3 -> if (clip == null) rejected("") else TrimEdits.trim(t, fm, clip.id, ClipEdge.entries.random(r), at, ripple = r.nextBoolean())
            4 -> if (clip == null) rejected("") else ClipEdits.delete(t, listOf(clip.id))
            5 -> if (clip == null) rejected("") else ClipEdits.rippleDelete(t, fm, listOf(clip.id))
            6 -> if (clip == null) rejected("") else ClipPlacement.duplicate(t, fm, listOf(clip.id))
            7 -> ClipPlacement.paste(t, fm, ClipPlacement.copy(t, clips.shuffled(r).take(2).map { it.id }), at)
            8 -> if (clip == null) rejected("") else if (r.nextBoolean()) ClipEdits.unlink(t, listOf(clip.id)) else ClipEdits.link(t, clips.shuffled(r).take(2).map { it.id })
            9 -> TrackEdits.add(t, TrackKind.entries.random(r))
            10 -> if (track == null || t.tracks.size < 3) rejected("") else TrackEdits.delete(t, track.id)
            11 -> if (track == null) rejected("") else TrackEdits.setLocked(t, track.id, r.nextInt(4) == 0)
            12 -> if (track == null) rejected("") else if (track.kind == TrackKind.VIDEO) TrackEdits.setHidden(t, track.id, r.nextBoolean()) else TrackEdits.setMuted(t, track.id, r.nextBoolean())
            13 -> if (track == null) rejected("") else TrackEdits.move(t, track.id, r.nextBoolean())
            14 -> if (track == null) rejected("") else TrackEdits.rename(t, track.id, "Track ${r.nextInt(100)}")
            15 -> MarkerEdits.addMarker(t, fm, at, "m")
            else -> when (r.nextInt(3)) {
                0 -> MarkerEdits.setIn(t, fm, at)
                1 -> MarkerEdits.setOut(t, fm, at)
                else -> t.markers.randomOrNull(r)?.let { MarkerEdits.removeMarker(t, it.id) } ?: rejected("")
            }
        }
    }

    private companion object {
        val OPS = listOf("add", "move", "split", "trim", "delete", "rippleDelete", "duplicate", "paste", "link/unlink",
            "addTrack", "deleteTrack", "lock", "hide/mute", "moveTrack", "renameTrack", "marker", "in/out")
    }
}
