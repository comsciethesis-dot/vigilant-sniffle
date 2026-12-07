package com.vedit.feature.editor

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.vedit.core.model.VLog
import com.vedit.engine.export.DestinationCopy
import com.vedit.engine.export.ExportJob
import com.vedit.engine.export.ExportJobs
import com.vedit.engine.export.ExportRequest
import com.vedit.engine.export.ExportService
import com.vedit.engine.export.ExportState
import com.vedit.engine.export.EncoderSupport
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportPlan
import com.vedit.engine.export.plan.ExportPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The export sheet's checks before anything is encoded (EXP-05, DEV-03, DEV-04). */
sealed interface ExportCheck {
    data object Checking : ExportCheck
    /** Ready to export with [encoderName]; [freeBytes] free where the temp file goes. */
    data class Ready(val plan: ExportPlan, val encoderName: String, val hardware: Boolean, val freeBytes: Long) : ExportCheck
    /** Can't export: every reason, with the plan when there is one (for the size shown). */
    data class Refused(val reasons: List<String>, val plan: ExportPlan?) : ExportCheck
}

/**
 * Starts exports from the editor (EXP-01..EXP-05): checks the project (planner, media, encoder, free
 * space), freezes what the preview is showing into an [ExportJob] and hands it to [ExportJobs], which
 * runs it in [ExportService]. The project itself is never written by an export.
 */
class ExportController(context: Context, private val scope: CoroutineScope, private val playback: PlaybackController) {
    private val appContext = context.applicationContext
    private val _check = MutableStateFlow<ExportCheck>(ExportCheck.Checking)
    val check: StateFlow<ExportCheck> = _check.asStateFlow()
    val state: StateFlow<ExportState> = ExportJobs.state

    /** Runs the checks for the project as the preview has it now. */
    fun refresh() {
        _check.value = ExportCheck.Checking
        val inputs = playback.currentInputs ?: return
        scope.launch {
            _check.value = withContext(Dispatchers.IO) {
                val m = inputs.manifest
                val reasons = mutableListOf<String>()
                val plan = ExportPlanner.plan(m.settings, m.timeline).getOrElse { reasons += it.message ?: "Nothing to export."; null }
                val sound = inputs.soundUnavailable.associateWith { id ->
                    inputs.checks[id]?.soundProblem ?: inputs.missing[id]?.let { "the file is missing (${it.trimEnd('.')}). Relink it in Project › Media." } ?: "its sound can't be decoded."
                }
                reasons += ExportPlanner.mediaProblems(m.timeline, inputs.media, inputs.pictureUnavailable, sound)
                var encoder: EncoderDecision.Use? = null
                when (val d = EncoderSupport.choose(m.settings.resolution, m.settings.frameRate)) {
                    is EncoderDecision.Use -> encoder = d
                    is EncoderDecision.Refuse -> reasons += d.reason
                }
                val free = ExportService.freeBytes(appContext)
                plan?.let { p -> ExportPlanner.storageProblem(p, free)?.let { reasons += it } }
                if (reasons.isEmpty() && plan != null && encoder != null) ExportCheck.Ready(plan, encoder.name, encoder.hardware, free)
                else ExportCheck.Refused(reasons, plan)
            }
        }
    }

    /** Starts the export to [destination]; false if the checks no longer pass or an export is running. */
    fun start(destination: Uri, displayName: String): Boolean {
        val ready = _check.value as? ExportCheck.Ready ?: return false
        val inputs = playback.currentInputs ?: return false
        val m = inputs.manifest
        playback.pause()
        val job = ExportJob(
            projectId = m.id, projectName = m.name, timeline = m.timeline, settings = m.settings,
            render = inputs.render().project, audio = inputs.audio(), plan = ready.plan,
            encoderName = ready.encoderName, budget = playback.decodeBudget,
        )
        VLog.i(TAG, "Export ${ready.plan.resolution} ${ready.plan.frameRate.label} fps, ${ready.plan.frameCount} frames with ${ready.encoderName}")
        return ExportJobs.start(appContext, ExportRequest(job, destination, displayName))
    }

    fun cancel() = ExportJobs.cancel(appContext)
    fun acknowledge() = ExportJobs.acknowledge()

    /** A destination the owner created in the picker but didn't export to: removed, so no empty file stays. */
    fun discard(destination: Uri) = scope.launch(Dispatchers.IO) { DestinationCopy.deleteDocument(appContext.contentResolver, destination) }

    /** The file name of [uri] and where it is, for "Saved to …". */
    fun describe(uri: Uri): String {
        val name = runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        val path = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()?.substringAfter(':', "")?.takeIf { it.isNotBlank() }
        return path ?: name ?: uri.lastPathSegment ?: uri.toString()
    }

    companion object {
        private const val TAG = "ExportController"
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm")

        /** Default file name: the project name plus the date and time (EXP-03). */
        fun defaultFileName(projectName: String, now: LocalDateTime): String {
            val safe = projectName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "VEDIT export" }
            return "$safe ${now.format(STAMP)}.mp4"
        }
    }
}
