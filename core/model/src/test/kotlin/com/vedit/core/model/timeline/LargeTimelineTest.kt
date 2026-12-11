package com.vedit.core.model.timeline

import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * TL-26: a 500-clip project stays responsive. 300 videos on the main track, 100 photos on an overlay track and
 * 100 songs on an audio track; 300 random edits (split, move, trim, delete, duplicate) each go through undo history
 * as in the editor. Measured, and printed: every edit is one pure function call, so the times here are what the
 * editor waits for before it draws again (the phone's CPU is faster than CI's).
 */
class LargeTimelineTest {
    private val fm = fm25

    private fun build(): Timeline {
        var t = Timeline()
        var end = 0L
        for (i in 0 until 300) {
            t = ClipPlacement.addMedia(t, fm, MediaSource("v$i", MediaType.VIDEO, 2_000_000, hasAudio = false), end).ok()
            end = t.durationUs
        }
        for (i in 0 until 100) t = ClipPlacement.addOverlay(t, fm, MediaSource("p$i", MediaType.IMAGE, null, false), i * 6_000_000L, 3_000_000).ok()
        for (i in 0 until 100) t = ClipPlacement.addMedia(t, fm, MediaSource("a$i", MediaType.AUDIO, 5_000_000, true), i * 6_000_000L).ok()
        return t
    }

    @Test fun fiveHundredClipsEditQuickly() {
        val buildStart = System.nanoTime()
        var t = build()
        val buildMs = (System.nanoTime() - buildStart) / 1e6
        assertTrue("at least 500 clips, got ${t.allClips().count()}", t.allClips().count() >= 500)
        TimelineValidator.problems(t, fm).let { assertTrue("invariants: $it", it.isEmpty()) }
        var history = UndoHistory(t)
        val rnd = Random(26)
        val times = ArrayList<Long>()
        var applied = 0
        repeat(300) { n ->
            val clips = t.allClips().toList()
            val (_, c) = clips[rnd.nextInt(clips.size)]
            val started = System.nanoTime()
            val r = when (n % 5) {
                0 -> ClipEdits.split(t, fm, fm.timeOf(fm.frameOf((c.startUs + c.endUs) / 2)), listOf(c.id))
                1 -> ClipEdits.move(t, fm, listOf(c.id), c.id, (c.startUs + fm.timeOf(rnd.nextLong(-20, 20))).coerceAtLeast(0))
                2 -> TrimEdits.trim(t, fm, c.id, ClipEdge.TAIL, c.endUs - fm.timeOf(2))
                3 -> ClipEdits.delete(t, listOf(c.id))
                else -> ClipPlacement.duplicate(t, fm, listOf(c.id))
            }
            if (r is EditResult.Applied) {
                t = r.timeline
                history = history.record(t)
                applied++
            }
            times += System.nanoTime() - started
        }
        TimelineValidator.problems(t, fm).let { assertTrue("invariants after 300 edits: $it", it.isEmpty()) }
        // Undo all the way back is instant too: snapshots, not replays.
        val undoStart = System.nanoTime()
        while (history.past.isNotEmpty()) history = history.undo()
        val undoMs = (System.nanoTime() - undoStart) / 1e6
        assertEquals("undo history is bounded at ${UndoHistory.DEFAULT_LIMIT}", minOf(applied, UndoHistory.DEFAULT_LIMIT), history.future.size)
        val sorted = times.sorted()
        val p50 = sorted[sorted.size / 2] / 1e6
        val p95 = sorted[sorted.size * 95 / 100] / 1e6
        val max = sorted.last() / 1e6
        println("TL-26: built ${t.allClips().count()} clips in %.1f ms; $applied of 300 edits applied; per edit p50 %.2f ms, p95 %.2f ms, max %.2f ms; undo of ${history.future.size} in %.2f ms"
            .format(buildMs, p50, p95, max, undoMs))
        // One display frame is 16.7 ms at 60 Hz: the typical edit must fit well inside it.
        assertTrue("p95 %.2f ms".format(p95), p95 < 16.0)
        assertTrue("max %.2f ms".format(max), max < 250.0)
    }
}
