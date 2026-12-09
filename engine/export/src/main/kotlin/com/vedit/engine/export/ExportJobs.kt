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
    ) : ExportState
    data class Failed(val projectId: String, val message: String) : ExportState
    data class Cancelled(val projectId: String) : ExportState

    enum class Phase { MEASURING, ENCODING, SAVING }
}

/** What the owner asked for: the frozen [job], where it goes and under which name. */
data class ExportRequest(val job: ExportJob, val destination: ExportDestination, val displayName: String)

/**
 * The one export of the app (EXP-04): started here, run by [ExportService] in a mediaProcessing
 * foreground service, and observed by the editor through [state].
 */
object ExportJobs {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    @Volatile internal var pending: ExportRequest? = null
        private set

    val busy: Boolean get() = _state.value is ExportState.Running

    /** Starts [request]; refused (returns false) while another export runs. */
    fun start(context: Context, request: ExportRequest): Boolean {
        synchronized(this) {
            if (busy) return false
            pending = request
            _state.value = ExportState.Running(request.job.projectId, request.displayName, ExportState.Phase.ENCODING, ExportProgress(0.0, null, false))
        }
        context.startForegroundService(Intent(context, ExportService::class.java).setAction(ExportService.ACTION_START))
        return true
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
