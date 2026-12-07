package com.vedit.core.model.timeline

/**
 * Snapping (TL-19): while dragging, a time within the snap distance of a clip edge, the playhead or a
 * marker jumps to it. With magnetic snapping off, times are left alone. The distance is given in
 * microseconds; the UI derives it from a fixed on-screen distance and the current zoom.
 */
object Snapping {
    /** A snap target and what it is, so the UI can show what was snapped to. */
    data class Target(val timeUs: Long, val kind: Kind) {
        enum class Kind { CLIP_EDGE, PLAYHEAD, MARKER, IN_OUT, START }
    }

    data class Result(val timeUs: Long, val target: Target?)

    /** Everything a drag can snap to: clip edges (except [excludeClipIds]), the playhead, markers, in/out and 0. */
    fun targets(t: Timeline, playheadUs: Long, excludeClipIds: Set<String> = emptySet()): List<Target> {
        val list = ArrayList<Target>()
        list += Target(0, Target.Kind.START)
        list += Target(playheadUs, Target.Kind.PLAYHEAD)
        t.allClips().forEach { (_, c) ->
            if (c.id !in excludeClipIds) {
                list += Target(c.startUs, Target.Kind.CLIP_EDGE)
                list += Target(c.endUs, Target.Kind.CLIP_EDGE)
            }
        }
        t.markers.forEach { list += Target(it.timeUs, Target.Kind.MARKER) }
        t.inUs?.let { list += Target(it, Target.Kind.IN_OUT) }
        t.outUs?.let { list += Target(it, Target.Kind.IN_OUT) }
        return list
    }

    /** Snaps one time, for example a trim edge or the playhead. */
    fun snapPoint(timeUs: Long, targets: List<Target>, thresholdUs: Long, enabled: Boolean): Result {
        if (!enabled || thresholdUs <= 0) return Result(timeUs, null)
        val best = nearest(timeUs, targets) ?: return Result(timeUs, null)
        return if (kotlin.math.abs(best.timeUs - timeUs) <= thresholdUs) Result(best.timeUs, best) else Result(timeUs, null)
    }

    /**
     * Snaps a moving range `[startUs, startUs + lengthUs)`: whichever of its two edges is closer to a
     * target (within the threshold) snaps. Returns the new start.
     */
    fun snapRange(startUs: Long, lengthUs: Long, targets: List<Target>, thresholdUs: Long, enabled: Boolean): Result {
        if (!enabled || thresholdUs <= 0) return Result(startUs, null)
        val head = snapPoint(startUs, targets, thresholdUs, true)
        val tail = snapPoint(startUs + lengthUs, targets, thresholdUs, true)
        val headDist = head.target?.let { kotlin.math.abs(it.timeUs - startUs) }
        val tailDist = tail.target?.let { kotlin.math.abs(it.timeUs - (startUs + lengthUs)) }
        return when {
            headDist == null && tailDist == null -> Result(startUs, null)
            tailDist == null || (headDist != null && headDist <= tailDist) -> head
            else -> Result(tail.timeUs - lengthUs, tail.target)
        }
    }

    private fun nearest(timeUs: Long, targets: List<Target>): Target? {
        var best: Target? = null
        var bestDist = Long.MAX_VALUE
        for (target in targets) {
            val d = kotlin.math.abs(target.timeUs - timeUs)
            if (d < bestDist) {
                best = target
                bestDist = d
            }
        }
        return best
    }
}
