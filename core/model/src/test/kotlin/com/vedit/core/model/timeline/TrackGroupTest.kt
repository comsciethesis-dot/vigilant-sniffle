package com.vedit.core.model.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackGroupTest {
    private val t = Timeline(
        tracks = listOf(
            Track("v1", TrackKind.VIDEO, "Video 1"),
            Track("x1", TrackKind.TEXT, "Text 1"),
            Track("a1", TrackKind.AUDIO, "Audio 1"),
            Track("a2", TrackKind.AUDIO, "Audio 2"),
        ),
        nextId = 5,
    )

    private fun Timeline.after(r: EditResult) = (r as? EditResult.Applied ?: error("rejected: $r")).timeline
    private fun Timeline.g(id: String) = track(id)!!.groupId

    @Test fun groupingAndFlagsActOnTheWholeGroupAsFarAsEachKindAllows() {
        val g = t.after(TrackEdits.group(t, "v1", "a1")).let { it.after(TrackEdits.group(it, "x1", "v1")) }
        assertEquals(listOf("g5", "g5", "g5", null), g.tracks.map { it.groupId })
        assertEquals(mapOf("g5" to "Group 1"), TrackEdits.groupNames(g))
        val locked = g.after(TrackEdits.setLocked(g, "a1", true))
        assertEquals(listOf(true, true, true, false), locked.tracks.map { it.locked })
        val hidden = g.after(TrackEdits.setHidden(g, "v1", true))
        assertEquals(listOf(true, true, false, false), hidden.tracks.map { it.hidden })
        val muted = g.after(TrackEdits.setMuted(g, "v1", true))
        assertEquals(listOf(true, false, true, false), muted.tracks.map { it.muted })
        val solo = g.after(TrackEdits.setSolo(g, "a1", true))
        assertEquals(listOf(false, false, true, false), solo.tracks.map { it.solo })
    }

    @Test fun joiningAnotherGroupBringsTheOldGroupAlongAndSmallGroupsEnd() {
        val two = t.after(TrackEdits.group(t, "v1", "x1")).let { it.after(TrackEdits.group(it, "a1", "a2")) }
        assertTrue(two.g("v1") != two.g("a1"))
        val merged = two.after(TrackEdits.group(two, "v1", "a1"))
        assertEquals(1, merged.tracks.mapNotNull { it.groupId }.distinct().size)
        assertTrue(TrackEdits.group(merged, "v1", "a2") is EditResult.Rejected)
        val pair = t.after(TrackEdits.group(t, "a1", "a2"))
        val left = pair.after(TrackEdits.ungroup(pair, "a1"))
        assertNull(left.g("a2"))
        val deleted = pair.after(TrackEdits.delete(pair, "a2"))
        assertNull(deleted.g("a1"))
        assertTrue(TrackEdits.ungroup(t, "v1") is EditResult.Rejected)
    }
}
