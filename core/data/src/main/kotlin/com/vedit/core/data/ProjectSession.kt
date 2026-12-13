package com.vedit.core.data

import com.vedit.core.model.AspectRatio
import com.vedit.core.model.CanvasRules
import com.vedit.core.model.FrameMath
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.ProjectState
import com.vedit.core.model.timeline.Conform
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.LastingText
import com.vedit.core.model.transition.Transitions
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.UndoHistory
import com.vedit.core.project.AutosaveController
import com.vedit.core.project.AutosaveState
import com.vedit.core.project.ProjectManifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * An open project. Edits are pure functions on the manifest; each one marks the session dirty and
 * autosave persists it (debounced, on an interval, and on [flush]).
 *
 * Timeline edits go through [edit], which records them in the undo history (TL-23), so every timeline
 * change, track changes included, can be undone. The history lives as long as the session.
 */
class ProjectSession internal constructor(
    initial: ProjectManifest,
    /** Name of the backup used to open the project, if its manifest was damaged. */
    val recoveredFromBackup: String?,
    private val scope: CoroutineScope,
    intervalMs: () -> Long,
    private val persist: suspend (ProjectManifest) -> ProjectManifest,
) {
    val id: String = initial.id
    private val _manifest = MutableStateFlow(initial)
    val manifest: StateFlow<ProjectManifest> = _manifest.asStateFlow()

    private val autosave = AutosaveController(scope, DEBOUNCE_MS, intervalMs) { save() }
    val saveState: StateFlow<AutosaveState> = autosave.state

    private val editLock = Any()
    private val _history = MutableStateFlow(UndoHistory(ProjectState(initial.timeline, initial.settings)))
    /**
     * Undo history of the timeline and the canvas settings; [UndoHistory.present] always equals the
     * manifest's timeline and settings, so an aspect-ratio change undoes like a timeline edit.
     */
    val history: StateFlow<UndoHistory<ProjectState>> = _history.asStateFlow()

    /** Frame helper for the project's current frame rate. */
    val frameMath: FrameMath get() = FrameMath(_manifest.value.settings.frameRate)

    internal fun start() = autosave.start()

    /** Applies [transform] to the manifest and schedules an autosave if anything changed. */
    fun update(transform: (ProjectManifest) -> ProjectManifest) {
        var changed = false
        _manifest.update { old -> transform(old).also { changed = it != old } }
        if (changed) autosave.markDirty()
    }

    /**
     * Applies a timeline edit, a pure function of the current timeline, and records it for undo.
     * A refused or unchanged edit changes nothing. Returns the result so the UI can show a refusal.
     * An Original project takes the shape of the first video or photo an edit adds ([CanvasRules]).
     */
    fun edit(op: (Timeline) -> EditResult): EditResult = synchronized(editLock) {
        val m = _manifest.value
        val current = m.timeline
        // Transitions whose clips no longer touch are dropped here, once for every kind of edit (FX-08), and lasting
        // text is kept over the whole video (TXT-14).
        val result = op(current).let { r ->
            if (r is EditResult.Applied) r.copy(timeline = LastingText.settle(current, Transitions.prune(r.timeline), FrameMath(m.settings.frameRate))) else r
        }
        if (result is EditResult.Applied && result.timeline != current) {
            val settings = CanvasRules.afterEdit(m.settings, current, result.timeline, m.media.associateBy { it.id })
            _history.value = _history.value.record(ProjectState(result.timeline, settings))
            update { it.copy(timeline = result.timeline, settings = settings) }
        }
        result
    }

    /**
     * The Aspect ratio tool (UI-05): [aspect], or Original when null. Keeps the resolution class and the
     * frame rate; clips stay fit and centred. Undoable.
     */
    fun changeCanvas(aspect: AspectRatio?) = synchronized(editLock) {
        val m = _manifest.value
        val settings = CanvasRules.choose(m.settings, aspect, m.timeline, m.media.associateBy { it.id })
        if (settings != m.settings) {
            _history.value = _history.value.record(ProjectState(m.timeline, settings))
            update { it.copy(settings = settings) }
        }
    }

    /** Undoes the last timeline edit. Returns false if there is nothing to undo. */
    fun undo(): Boolean = step { it.undo() }

    /** Redoes the last undone timeline edit. Returns false if there is nothing to redo. */
    fun redo(): Boolean = step { it.redo() }

    private fun step(move: (UndoHistory<ProjectState>) -> UndoHistory<ProjectState>): Boolean = synchronized(editLock) {
        val before = _history.value
        val after = move(before)
        if (after === before) return false
        _history.value = after
        update { it.copy(timeline = after.present.timeline, settings = after.present.settings) }
        true
    }

    /**
     * Changes the project settings (PRJ-11). A new frame rate re-aligns the timeline to the new frames;
     * that cannot be undone, so the undo history starts over. Other changes (resolution, aspect ratio)
     * are undoable. Choosing Original takes the shape of the first picture on the timeline. Refused if a
     * clip would become too short.
     */
    fun changeSettings(requested: ProjectSettings): EditResult = synchronized(editLock) {
        val m = _manifest.value
        val settings = if (requested.originalAspect) CanvasRules.choose(requested, null, m.timeline, m.media.associateBy { it.id }) else requested
        val from = FrameMath(m.settings.frameRate)
        val to = FrameMath(settings.frameRate)
        val result = Conform.toFrameRate(m.timeline, from, to).let { r ->
            if (r is EditResult.Applied) r.copy(timeline = LastingText.settle(null, r.timeline, to)) else r
        }
        if (result is EditResult.Applied) {
            val state = ProjectState(result.timeline, settings)
            _history.value = if (from != to) _history.value.reset(state) else _history.value.record(state)
            update { it.copy(settings = settings, timeline = result.timeline) }
        }
        result
    }

    /**
     * A new project's automatic format ([com.vedit.core.model.AutoFormat]), set before its first edit.
     * Not an undo step: the history starts from it. Refused once the timeline has clips.
     */
    fun setInitialSettings(settings: ProjectSettings) = synchronized(editLock) {
        val m = _manifest.value
        check(m.timeline.isEmpty) { "The project already has clips; its format can only change in its settings." }
        _history.value = _history.value.reset(ProjectState(m.timeline, settings))
        update { it.copy(settings = settings) }
    }

    /** Renames the project (PRJ-05) from the editor's top bar. Saved with the next autosave; not an undo step. */
    fun rename(name: String) {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "A project needs a name." }
        update { it.copy(name = clean.take(100)) }
    }

    /** Saves pending edits now. Returns true if everything is on disk. */
    suspend fun flush(): Boolean = autosave.flush()

    internal fun dispose() {
        autosave.stop()
        scope.cancel()
    }

    private suspend fun save() {
        val snapshot = _manifest.value
        val saved = persist(snapshot)
        _manifest.update { current -> if (current == snapshot) saved else current.copy(modifiedAtMs = saved.modifiedAtMs) }
    }

    companion object {
        const val DEBOUNCE_MS = 1_500L
    }
}
