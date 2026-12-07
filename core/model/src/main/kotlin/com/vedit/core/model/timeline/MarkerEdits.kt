package com.vedit.core.model.timeline

import com.vedit.core.model.FrameMath

/** Markers (TL-21) and in/out points (TL-22). Times are snapped to frames. */
object MarkerEdits {
    const val MAX_LABEL_LENGTH = 60

    fun addMarker(t: Timeline, fm: FrameMath, atUs: Long, label: String = ""): EditResult {
        val at = fm.snap(atUs).coerceAtLeast(0)
        if (t.markers.any { it.timeUs == at }) return rejected("There is already a marker at this frame.")
        val gen = t.ids()
        val marker = Marker(gen.marker(), at, label.trim().take(MAX_LABEL_LENGTH))
        return applied(gen.commit(t.copy(markers = (t.markers + marker).sortedBy { it.timeUs })))
    }

    fun removeMarker(t: Timeline, markerId: String): EditResult {
        if (t.markers.none { it.id == markerId }) return rejected("That marker no longer exists.")
        return applied(t.copy(markers = t.markers.filterNot { it.id == markerId }))
    }

    fun renameMarker(t: Timeline, markerId: String, label: String): EditResult {
        if (t.markers.none { it.id == markerId }) return rejected("That marker no longer exists.")
        val clean = label.trim().take(MAX_LABEL_LENGTH)
        return applied(t.copy(markers = t.markers.map { if (it.id == markerId) it.copy(label = clean) else it }))
    }

    fun setIn(t: Timeline, fm: FrameMath, atUs: Long): EditResult {
        val at = fm.snap(atUs).coerceAtLeast(0)
        val out = t.outUs
        if (out != null && at >= out) return rejected("The in point must be before the out point.")
        return applied(t.copy(inUs = at))
    }

    fun setOut(t: Timeline, fm: FrameMath, atUs: Long): EditResult {
        val at = fm.snap(atUs).coerceAtLeast(0)
        val inPoint = t.inUs
        if (inPoint != null && at <= inPoint) return rejected("The out point must be after the in point.")
        if (at == 0L) return rejected("The out point must be after the start of the timeline.")
        return applied(t.copy(outUs = at))
    }

    fun clearInOut(t: Timeline): EditResult {
        if (t.inUs == null && t.outUs == null) return rejected("No in or out point is set.")
        return applied(t.copy(inUs = null, outUs = null))
    }
}
