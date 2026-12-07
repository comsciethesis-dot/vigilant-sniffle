package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** MED-10 relink fix: clips are clamped to the new file's length, the changes are listed, and Undo restores them. */
class RelinkEditsTest {
    /** v1 (10 s, with sound) split at frame 120, so its second half reads source 4.8–10 s; v2 and a song are untouched. */
    private fun splitTimeline(): Timeline {
        val t = sampleTimeline()
        val v1 = t.clipsOn("Video 1").first { it.mediaId == "v1" }
        return ClipEdits.split(t, fm25, f(120), listOf(v1.id)).ok().valid()
    }

    @Test fun shorterFileShortensAndRemovesClipsAndListsThem() {
        val t = splitTimeline()
        val (head, tail) = t.clipsOn("Video 1").filter { it.mediaId == "v1" }
        val tailSound = t.withLinked(listOf(tail.id)).single { it != tail.id }

        // A 3 s file (75 frames): the first half (source 0–4.8 s) keeps 75 frames; the second half starts at 4.8 s and is gone.
        val conform = RelinkEdits.conformToSource(t, fm25, "v1", 3_000_000)
        val after = conform.result.ok().valid()
        assertEquals(f(75), after.clip(head.id)!!.endUs)
        assertEquals(3_000_000L, after.clip(head.id)!!.sourceDurationUs)
        assertNull(after.clip(tail.id))
        assertNull(after.clip(tailSound))
        // The other media's clips are untouched.
        assertEquals(t.clipsOn("Video 1").single { it.mediaId == "v2" }, after.clipsOn("Video 1").single { it.mediaId == "v2" })
        assertEquals(t.clipsOn("Audio 2"), after.clipsOn("Audio 2"))

        // Every change is listed, in time order: the picture and its sound for each half.
        assertEquals(4, conform.changes.size)
        val shortened = conform.changes.filter { it.newEndUs != null }
        val removed = conform.changes.filter { it.newEndUs == null }
        assertEquals(setOf("Video 1", "Audio 1"), shortened.map { it.trackName }.toSet())
        assertTrue(shortened.all { it.oldEndUs == f(120) && it.newEndUs == f(75) })
        assertEquals(setOf(tail.id, tailSound), removed.map { it.clipId }.toSet())
    }

    @Test fun longerOrEqualFileChangesNoClipButRecordsTheNewLength() {
        val t = splitTimeline()
        val conform = RelinkEdits.conformToSource(t, fm25, "v1", 12_000_000)
        val after = conform.result.ok().valid()
        assertTrue(conform.changes.isEmpty())
        after.allClips().filter { it.second.mediaId == "v1" }.forEach { (_, c) ->
            assertEquals(12_000_000L, c.sourceDurationUs)
            assertEquals(t.clip(c.id)!!.copy(sourceDurationUs = 12_000_000), c)
        }
    }

    @Test fun lockedTracksAreClampedTooAndUndoRestoresTheOldLengths() {
        var t = splitTimeline()
        t = TrackEdits.setLocked(t, t.named("Video 1").id, true).ok()
        val history = UndoHistory(t)
        val conform = RelinkEdits.conformToSource(t, fm25, "v1", 6_000_000)
        val after = conform.result.ok().valid()
        // The second half reads 4.8 s onwards: 1.2 s (30 frames) of the 6 s file is left.
        val tail = t.clipsOn("Video 1").filter { it.mediaId == "v1" }[1]
        assertEquals(tail.startUs + f(30), after.clip(tail.id)!!.endUs)
        val undone = history.record(after).undo()
        assertEquals(t, undone.present)
    }

    @Test fun photosAreNeverChanged() {
        val t = Timeline().add(photo("p1"), 0)
        val conform = RelinkEdits.conformToSource(t, fm25, "p1", 1_000_000)
        assertEquals(t, conform.result.ok())
        assertTrue(conform.changes.isEmpty())
    }
}
