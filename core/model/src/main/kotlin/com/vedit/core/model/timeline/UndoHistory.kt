package com.vedit.core.model.timeline

/**
 * Undo and redo (TL-23): a bounded stack of timeline snapshots (CLAUDE.md: default 200). Immutable;
 * every call returns a new history. Snapshots share unchanged tracks and clips, so they are cheap.
 * [past] is oldest first; [future] has the most recently undone state last.
 */
data class UndoHistory(
    val present: Timeline,
    val past: List<Timeline> = emptyList(),
    val future: List<Timeline> = emptyList(),
    val limit: Int = DEFAULT_LIMIT,
) {
    init {
        require(limit >= 1) { "Undo limit must be at least 1" }
    }

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Records [next] as the result of an edit. A no-op edit is not recorded. Clears redo. */
    fun record(next: Timeline): UndoHistory {
        if (next == present) return this
        return copy(present = next, past = (past + present).takeLast(limit), future = emptyList())
    }

    fun undo(): UndoHistory {
        if (past.isEmpty()) return this
        return copy(present = past.last(), past = past.dropLast(1), future = future + present)
    }

    fun redo(): UndoHistory {
        if (future.isEmpty()) return this
        return copy(present = future.last(), future = future.dropLast(1), past = (past + present).takeLast(limit))
    }

    /** Starts over from [timeline] with nothing to undo, for example after the project frame rate changed. */
    fun reset(timeline: Timeline): UndoHistory = UndoHistory(timeline, limit = limit)

    companion object {
        const val DEFAULT_LIMIT = 200
    }
}
