package com.vedit.engine.export.plan

import com.vedit.core.model.ExportRangeKind
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Timeline

/**
 * Which timeline frames an export covers (EXP-12): the whole timeline, in to out, or the span of the selected clips.
 * Ends are snapped to the nearest frame and kept inside the timeline. Refusals say what to do instead. Pure.
 */
object ExportRanges {
    /** First frame and the frame after the last, or the reason this range can't be exported. */
    fun frames(t: Timeline, fm: FrameMath, kind: ExportRangeKind, selection: Collection<String>): Result<Pair<Long, Long>> {
        val total = fm.frameOf(t.durationUs)
        val (start, end) = when (kind) {
            ExportRangeKind.WHOLE -> return Result.success(0L to total)
            ExportRangeKind.IN_OUT -> {
                if (t.inUs == null && t.outUs == null) return fail("There are no in or out points. Set them on the timeline, or export the whole timeline.")
                fm.nearestFrame(t.inUs ?: 0L) to fm.nearestFrame(t.outUs ?: t.durationUs)
            }
            ExportRangeKind.SELECTION -> {
                val clips = t.allClips().map { it.second }.filter { it.id in selection }.toList()
                if (clips.isEmpty()) return fail("No clip is selected. Select the clips to export on the timeline, or export the whole timeline.")
                fm.nearestFrame(clips.minOf { it.startUs }) to fm.nearestFrame(clips.maxOf { it.endUs })
            }
        }
        val s = start.coerceIn(0, total)
        val e = end.coerceIn(0, total)
        if (e <= s) return fail("The range to export is empty: it must last at least one frame inside the timeline.")
        return Result.success(s to e)
    }

    /** "0:04.20 to 0:09.00 (4.8 s)" for the sheet. */
    fun describe(fm: FrameMath, startFrame: Long, endFrame: Long): String {
        val a = fm.timeOf(startFrame)
        val b = fm.timeOf(endFrame)
        return "${clock(a)} to ${clock(b)} (${"%.1f".format(java.util.Locale.US, (b - a) / 1e6)} s)"
    }

    private fun clock(us: Long): String {
        val cs = us / 10_000
        return "%d:%02d.%02d".format(java.util.Locale.US, cs / 6000, (cs / 100) % 60, cs % 100)
    }

    private fun fail(reason: String): Result<Pair<Long, Long>> = Result.failure(IllegalStateException(reason))
}
