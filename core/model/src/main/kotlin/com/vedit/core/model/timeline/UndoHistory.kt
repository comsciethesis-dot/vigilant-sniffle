package com.vedit.core.model.timeline

/**
 * Undo and redo (TL-23): a bounded stack of snapshots (CLAUDE.md: default 200). Immutable; every call
 * returns a new history. The editor keeps snapshots of the timeline together with the canvas settings
 * ([com.vedit.core.model.ProjectState]), so an aspect-ratio change undoes like any edit. Snapshots share
 * unchanged tracks and clips, so they are cheap. [past] is oldest first; [future] has the most recently
 * undone state last.
 */
data class UndoHistory<T>(
    val present: T,
    val past: List<T> = emptyList(),
    val future: List<T> = emptyList(),
    val limit: Int = DEFAULT_LIMIT,
) {
    init {
        require(limit >= 1) { "Undo limit must be at least 1" }
    }

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Records [next] as the result of an edit. A no-op edit is not recorded. Clears redo. */
    fun record(next: T): UndoHistory<T> {
        if (next == present) return this
        return copy(present = next, past = (past + present).takeLast(limit), future = emptyList())
    }

    fun undo(): UndoHistory<T> {
        if (past.isEmpty()) return this
        return copy(present = past.last(), past = past.dropLast(1), future = future + present)
    }

    fun redo(): UndoHistory<T> {
        if (future.isEmpty()) return this
        return copy(present = future.last(), future = future.dropLast(1), past = (past + present).takeLast(limit))
    }

    /** Starts over from [state] with nothing to undo, for example after the project frame rate changed. */
    fun reset(state: T): UndoHistory<T> = UndoHistory(state, limit = limit)

    companion object {
        const val DEFAULT_LIMIT = 200
    }
}
