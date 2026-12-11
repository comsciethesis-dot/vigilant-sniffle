package com.vedit.engine.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The export the app is running or just finished; one at a time. */
sealed interface ExportState {
    data object Idle : ExportState
    data class Running(
        val projectId: String,
        val displayName: String,
        val phase: Phase,
        val progress: ExportProgress,
    ) : ExportState
    /** Saved at [uri]; [inGallery] when it went to Movies/VEDIT Studio. */
    data class Done(
        val projectId: String,
        val uri: Uri,
        val displayName: String,
        val bytes: Long,
        val elapsedMs: Long,
        val inGallery: Boolean = false,
        /** The mix's loudness before the master gain, when export loudness measured it (AUD-10). */
        val measuredLufs: Double? = null,
        /** "video/mp4", "audio/mp4" or "audio/wav" (EXP-13), for Open and Share. */
        val mimeType: String = "video/mp4",
    ) : ExportState
    data class Failed(val projectId: String, val message: String) : ExportState
    data class Cancelled(val projectId: String) : ExportState

    enum class Phase { MEASURING, ENCODING, SAVING }
}

/**
 * What the owner asked for: the frozen [job], where it goes and under which name. [summary] says what it makes,
 * for the queue and the history ("1080×1920 · 30 fps · H.264 · Whole timeline").
 */
data class ExportRequest(
    val job: ExportJob,
    val destination: ExportDestination,
    val displayName: String,
    val summary: String = "",
    val id: String = java.util.UUID.randomUUID().toString(),
)

/** An export waiting in the queue (EXP-14). */
data class QueuedExport(val id: String, val projectId: String, val projectName: String, val displayName: String, val summary: String)

/**
 * The app's exports (EXP-04, EXP-14): one runs at a time in [ExportService], a mediaProcessing foreground service;
 * more wait in [queue] and start in order, in the same service, when the one before ends. The editor observes the
 * running one through [state]; every ending is also kept in [ExportHistoryStore] (EXP-11).
 */
object ExportJobs {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private val waiting = ArrayDeque<ExportRequest>()
    private val _queue = MutableStateFlow<List<QueuedExport>>(emptyList())
    /** Exports waiting to start, in order (EXP-14). */
    val queue: StateFlow<List<QueuedExport>> = _queue.asStateFlow()

    @Volatile internal var pending: ExportRequest? = null
        private set

    val busy: Boolean get() = _state.value is ExportState.Running

    /** Starts [request], or queues it behind the running export (EXP-14). Returns true when it runs now. */
    fun start(context: Context, request: ExportRequest): Boolean {
        synchronized(this) {
            if (busy) {
                waiting.addLast(request)
                publishQueue()
                return false
            }
            pending = request
            _state.value = ExportState.Running(request.job.projectId, request.displayName, ExportState.Phase.ENCODING, ExportProgress(0.0, null, false))
        }
        context.startForegroundService(Intent(context, ExportService::class.java).setAction(ExportService.ACTION_START))
        return true
    }

    /** Takes [id] out of the queue; its picked document, if any, is deleted again. */
    fun remove(context: Context, id: String) {
        val removed = synchronized(this) {
            waiting.firstOrNull { it.id == id }?.also { waiting.remove(it); publishQueue() }
        } ?: return
        (removed.destination as? ExportDestination.Document)?.let { d ->
            Thread { DestinationCopy.deleteDocument(context.contentResolver, d.uri) }.start()
        }
    }

    /** The next queued export, now running; null when the queue is empty. Called by the service. */
    internal fun next(): ExportRequest? = synchronized(this) {
        val r = waiting.removeFirstOrNull() ?: return null
        publishQueue()
        _state.value = ExportState.Running(r.job.projectId, r.displayName, ExportState.Phase.ENCODING, ExportProgress(0.0, null, false))
        r
    }

    /** Every queued export, removed (Android stopped the service). */
    internal fun drain(): List<ExportRequest> = synchronized(this) { waiting.toList().also { waiting.clear(); publishQueue() } }

    private fun publishQueue() {
        _queue.value = waiting.map { QueuedExport(it.id, it.job.projectId, it.job.projectName, it.displayName, it.summary) }
    }

    fun cancel(context: Context) {
        if (!busy) return
        context.startService(Intent(context, ExportService::class.java).setAction(ExportService.ACTION_CANCEL))
    }

    /** The finished, failed or cancelled result was shown: back to idle. */
    fun acknowledge() {
        synchronized(this) { if (!busy) _state.value = ExportState.Idle }
    }

    internal fun take(): ExportRequest? = synchronized(this) { pending.also { pending = null } }

    internal fun update(state: ExportState) { _state.value = state }
}
