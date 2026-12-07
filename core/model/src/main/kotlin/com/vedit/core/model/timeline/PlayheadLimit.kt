package com.vedit.core.model.timeline

/**
 * Where the playhead may go (TL-18), CapCut-style: from 0 to the end of the last clip, never past it.
 * An empty timeline keeps it at 0. Dragging or adding a clip past the end extends the timeline, and
 * with it this limit.
 */
object PlayheadLimit {
    fun clamp(timeUs: Long, t: Timeline): Long = timeUs.coerceIn(0, t.durationUs)
}
