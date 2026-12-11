package com.vedit.feature.editor

import android.content.Context
import com.vedit.engine.render.plan.EffectMemory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.vedit.core.model.ExportDefaults
import com.vedit.core.model.ExportLocation
import com.vedit.core.model.ExportOptions
import com.vedit.core.model.VLog
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.export.DestinationCopy
import com.vedit.engine.export.EncoderSupport
import com.vedit.engine.export.ExportDestination
import com.vedit.engine.export.ExportJob
import com.vedit.engine.export.ExportJobs
import com.vedit.engine.export.ExportRequest
import com.vedit.engine.export.ExportService
import com.vedit.engine.export.ExportState
import com.vedit.engine.export.GallerySave
import com.vedit.engine.export.plan.EncoderDecision
import com.vedit.engine.export.plan.ExportAvailability
import com.vedit.engine.export.plan.ExportChoices
import com.vedit.engine.export.plan.ExportPlan
import com.vedit.engine.export.plan.ExportPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The export sheet's checks before anything is encoded (EXP-05, EXP-10, DEV-03, DEV-04). */
sealed interface ExportCheck {
    data object Checking : ExportCheck
    /** Ready to export with [encoderName]; [freeBytes] free where the temp file goes. */
    data class Ready(val plan: ExportPlan, val encoderName: String, val hardware: Boolean, val freeBytes: Long) : ExportCheck
    /** Can't export: every reason, with the plan when there is one (for the size shown). */
    data class Refused(val reasons: List<String>, val plan: ExportPlan?) : ExportCheck
}

/** What the sheet is set to: the options, the file name and where it goes. */
data class ExportSetup(
    val options: ExportOptions,
    /** File name without ".mp4"; used for the gallery and as the picker's suggestion. */
    val baseName: String,
    /** Null until the owner picks a document when the default is "Choose each time". */
    val destination: ExportDestination?,
    /** Where a picked document is, for the sheet. */
    val documentLabel: String? = null,
)

/**
 * Starts exports from the editor (EXP-01..EXP-09): the options (resolution, frame rate, quality), the
 * checks (planner, media, encoder limits at run time, free space), and the destination (the gallery by
 * default, or a document picked in the system picker). It freezes what the preview is showing into an
 * [ExportJob] and hands it to [ExportJobs], which runs it in [ExportService]. The project itself is
 * never written by an export.
 */
class ExportController(context: Context, private val scope: CoroutineScope, private val playback: PlaybackController) {
    private val appContext = context.applicationContext
    private val _check = MutableStateFlow<ExportCheck>(ExportCheck.Checking)
    val check: StateFlow<ExportCheck> = _check.asStateFlow()
    private val _choices = MutableStateFlow<ExportChoices?>(null)
    /** Every resolution and frame rate, with the encoder's reason where one can't be used (EXP-10). */
    val choices: StateFlow<ExportChoices?> = _choices.asStateFlow()
    private val _setup = MutableStateFlow<ExportSetup?>(null)
    val setup: StateFlow<ExportSetup?> = _setup.asStateFlow()
    val state: StateFlow<ExportState> = ExportJobs.state
    private var refreshJob: Job? = null

    /** The sheet opened: start from the Settings defaults (SET-06) for the project as it is now. */
    fun open(defaults: ExportDefaults, m: ProjectManifest, now: LocalDateTime = LocalDateTime.now()) {
        val old = _setup.value
        // A document picked earlier and never used is deleted again.
        (old?.destination as? ExportDestination.Document)?.let { discard(it.uri) }
        _setup.value = ExportSetup(
            options = defaults.optionsFor(m.settings),
            baseName = defaultBaseName(m.name, now),
            destination = if (defaults.location == ExportLocation.GALLERY) ExportDestination.Gallery(fileName(defaultBaseName(m.name, now))) else null,
        )
        refresh()
    }

    fun setOptions(options: ExportOptions) {
        val s = _setup.value ?: return
        if (s.options == options) return
        _setup.value = s.copy(options = options)
        refresh()
    }

    fun setBaseName(name: String) {
        val s = _setup.value ?: return
        val d = s.destination
        _setup.value = s.copy(baseName = name, destination = if (d is ExportDestination.Gallery) ExportDestination.Gallery(fileName(name)) else d)
    }

    /** The owner picked a document in the system picker ("Change"). */
    fun useDocument(uri: Uri) {
        val s = _setup.value ?: return
        (s.destination as? ExportDestination.Document)?.let { if (it.uri != uri) discard(it.uri) }
        _setup.value = s.copy(destination = ExportDestination.Document(uri), documentLabel = describe(uri))
    }

    /** Back to the gallery; a document picked before is deleted again. */
    fun useGallery() {
        val s = _setup.value ?: return
        (s.destination as? ExportDestination.Document)?.let { discard(it.uri) }
        _setup.value = s.copy(destination = ExportDestination.Gallery(fileName(s.baseName)), documentLabel = null)
    }

    /** Runs the checks for the project as the preview has it now, with the chosen options. */
    fun refresh() {
        val setup = _setup.value ?: return
        _check.value = ExportCheck.Checking
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val inputs = playback.awaitInputs()
            val (check, choices) = withContext(Dispatchers.IO) {
                val m = inputs.manifest
                val options = setup.options
                val reasons = mutableListOf<String>()
                val plan = ExportPlanner.plan(m.settings, m.timeline, options, inputs.media).getOrElse { reasons += it.message ?: "Nothing to export."; null }
                val sound = inputs.soundUnavailable.associateWith { id ->
                    inputs.checks[id]?.soundProblem ?: inputs.missing[id]?.let { "the file was renamed, moved or deleted. Tap the offline clip in the preview to relink it." } ?: "its sound can't be decoded."
                }
                reasons += ExportPlanner.mediaProblems(m.timeline, inputs.media, inputs.pictureUnavailable, sound)
                val size = ExportPlanner.outputSize(m.settings, options.resolution)
                var encoder: EncoderDecision.Use? = null
                when (val d = EncoderSupport.choose(size, options.frameRate)) {
                    is EncoderDecision.Use -> encoder = d
                    is EncoderDecision.Refuse -> reasons += d.reason
                }
                val free = ExportService.freeBytes(appContext)
                plan?.let { p -> ExportPlanner.storageProblem(p, free)?.let { reasons += it } }
                val check = if (reasons.isEmpty() && plan != null && encoder != null) ExportCheck.Ready(plan, encoder.name, encoder.hardware, free)
                else ExportCheck.Refused(reasons, plan)
                check to ExportAvailability.of(m.settings, options, EncoderSupport::candidates)
            }
            _check.value = check
            _choices.value = choices
        }
    }

    /** Starts the export; false if the checks no longer pass, there is no destination, or an export is running. */
    fun start(): Boolean {
        val setup = _setup.value ?: return false
        val destination = setup.destination ?: return false
        val ready = _check.value as? ExportCheck.Ready ?: return false
        val inputs = playback.currentInputs ?: return false
        val m = inputs.manifest
        playback.pause()
        val job = ExportJob(
            projectId = m.id, projectName = m.name, timeline = m.timeline, settings = m.settings,
            // Export always decodes the original files, never preview proxies (PRV-08).
            render = inputs.render().project.copy(proxies = emptyMap()), audio = inputs.audio(), plan = ready.plan,
            encoderName = ready.encoderName, budget = playback.decodeBudget, loudness = m.master.loudness,
            effectMemoryBytes = EffectMemory.measure(appContext),
        )
        val name = when (destination) {
            is ExportDestination.Gallery -> destination.fileName
            is ExportDestination.Document -> setup.documentLabel ?: fileName(setup.baseName)
        }
        VLog.i(TAG, "Export ${ready.plan.resolution} ${ready.plan.frameRate.label} fps (timeline ${ready.plan.timelineRate.label}), ${ready.plan.frameCount} frames, ${ready.plan.videoBitrate} bps with ${ready.encoderName}")
        val started = ExportJobs.start(appContext, ExportRequest(job, destination, name))
        if (started) _setup.value = setup.copy(destination = null)
        return started
    }

    fun cancel() = ExportJobs.cancel(appContext)
    fun acknowledge() = ExportJobs.acknowledge()

    /** The sheet closed without exporting: a picked but unused document is deleted again. */
    fun close() {
        (_setup.value?.destination as? ExportDestination.Document)?.let { discard(it.uri) }
        _setup.value = null
    }

    private fun discard(destination: Uri) = scope.launch(Dispatchers.IO) { DestinationCopy.deleteDocument(appContext.contentResolver, destination) }

    /** Where a finished export is, for "Saved to …". */
    fun describe(done: ExportState.Done): String =
        if (done.inGallery) "Gallery › ${GallerySave.RELATIVE_PATH} › ${done.displayName}" else describe(done.uri)

    /** The file name of [uri] and where it is. */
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
        private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        /**
         * A date in a name: 2026-12-08, 2026.12.08, 2026_12_08, 08-12-2026, 8/12/2026 or 20261208.
         * Auto-named projects ("Project 2026-12-08 21.29") already carry one.
         */
        private val DATE = Regex("""(?<!\d)(?:(?:19|20)\d{2}[-._/]\d{1,2}[-._/]\d{1,2}|\d{1,2}[-._/]\d{1,2}[-._/](?:19|20)\d{2}|(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01]))(?!\d)""")

        /** True if [name] already contains a date ([DATE]). */
        fun containsDate(name: String): Boolean = DATE.containsMatchIn(name)

        /**
         * Default name (EXP-04), without ".mp4": the project name, plus the date and time only when the
         * name doesn't already contain a date (owner request, M3 Part B2: no "… 2026-12-08 21.29 2026-12-08 21.29").
         */
        fun defaultBaseName(projectName: String, now: LocalDateTime): String {
            val safe = projectName.replace(UNSAFE, "_").trim().ifEmpty { "VEDIT export" }
            return if (containsDate(safe)) safe else "$safe ${now.format(STAMP)}"
        }

        /** [base] made safe for a file name, with ".mp4". */
        fun fileName(base: String): String {
            val safe = base.replace(UNSAFE, "_").trim().removeSuffix(".mp4").removeSuffix(".MP4").trim().ifEmpty { "VEDIT export" }
            return "$safe.mp4"
        }

        /** Kept for callers that want the full default name. */
        fun defaultFileName(projectName: String, now: LocalDateTime): String = fileName(defaultBaseName(projectName, now))
    }
}
