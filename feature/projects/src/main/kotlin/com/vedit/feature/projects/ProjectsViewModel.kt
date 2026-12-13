package com.vedit.feature.projects

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.ProjectIndexing
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.ProjectSort
import com.vedit.core.data.RecoveryOffer
import com.vedit.core.data.RecoveryRepository
import com.vedit.core.data.db.ProjectEntity
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.data.OpenResult
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.AutoFormat
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.VLog
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.ColorClips
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MediaSource
import com.vedit.feature.media.ImportFailure
import com.vedit.feature.media.MediaLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** What the new-project sheet chose (PRJ-22, PRJ-23): the canvas shape (or Original) and the colour of a colour clip. */
data class NewProjectChoice(val aspect: AspectRatio, val original: Boolean, val background: Int) {
    /**
     * Where the project starts: 1080p and 30 fps until a first video decides ([AutoFormat]), on a black canvas. The colour
     * is never the canvas's: it becomes a colour clip ([ColorClips]) when the project starts with just the colour.
     */
    fun base(): ProjectSettings = ProjectSettings.of(aspect, AutoFormat.FALLBACK_SHORT_SIDE, AutoFormat.FALLBACK_RATE, original)

    companion object {
        fun from(s: AppSettings) = NewProjectChoice(s.defaultAspect, s.defaultOriginal, s.defaultBackground)
    }
}

/** Folder filter on the projects screen (PRJ-18). */
sealed interface FolderFilter {
    data object All : FolderFilter
    data object None : FolderFilter
    data class Named(val name: String) : FolderFilter
}

data class ProjectsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val sort: ProjectSort = ProjectSort.LAST_OPENED,
    val folderFilter: FolderFilter = FolderFilter.All,
    val folders: List<String> = emptyList(),
    val projects: List<ProjectEntity> = emptyList(),
    val recent: List<ProjectEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProjectsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ProjectRepository,
    private val sessions: ProjectSessionManager,
    private val settingsRepository: SettingsRepository,
    recovery: RecoveryRepository,
    private val library: MediaLibrary,
) : ViewModel() {
    private val recoveryRepository = recovery
    private val query = MutableStateFlow("")
    private val folderFilter = MutableStateFlow<FolderFilter>(FolderFilter.All)
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    private val _openProject = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val openProject: SharedFlow<String> = _openProject

    val recoveryOffers: StateFlow<List<RecoveryOffer>> = recovery.offers

    val state: StateFlow<ProjectsUiState> = combine(
        query.flatMapLatest { repository.search(it) },
        repository.folders(),
        settingsRepository.settings,
        query,
        folderFilter,
    ) { rows, folders, settings, q, folder ->
        val filtered = rows.filter {
            when (folder) {
                FolderFilter.All -> true
                FolderFilter.None -> it.folder == null
                is FolderFilter.Named -> it.folder == folder.name
            }
        }
        ProjectsUiState(
            loading = false,
            query = q,
            sort = settings.projectSort,
            folderFilter = folder,
            folders = folders,
            projects = ProjectIndexing.sort(filtered, settings.projectSort),
            recent = if (q.isBlank() && folder == FolderFilter.All) ProjectIndexing.recent(rows) else emptyList(),
            settings = settings,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProjectsUiState())

    fun setQuery(q: String) { query.value = q }
    fun setFolderFilter(f: FolderFilter) { folderFilter.value = f }
    fun setSort(s: ProjectSort) = viewModelScope.launch { settingsRepository.setProjectSort(s) }
    fun dismissMessage() { _message.value = null }

    fun thumbnail(p: ProjectEntity): File? = p.thumbnailMediaId?.let { repository.thumbnailFile(p.id, it) }

    /**
     * New project, CapCut-style (PRJ-01, Part D): the owner picked [uris] in the photo picker (in the
     * order picked). Creates "Project <date time>", imports the files, takes the size class and frame rate
     * from the first video ([AutoFormat]), places the clips one after another on the main video track
     * (video sound linked), saves, and opens the editor. Nothing picked (cancel): nothing is created. If
     * none of the files can be used, the project is deleted again and the reasons are shown.
     */
    fun createFromMedia(uris: List<Uri>, folder: String?, now: Date = Date(), choice: NewProjectChoice? = null) {
        if (uris.isEmpty()) return
        run("Creating project…") {
            val defaults = choice?.let { rememberChoice(it); it.base() } ?: settingsRepository.current().defaultProjectSettings
            val created = repository.create(defaultName(now), defaults, folder)
            val session = when (val r = sessions.open(created.id)) {
                is OpenResult.Opened -> r.session
                is OpenResult.Failed -> error(r.message)
            }
            val report = try {
                library.import(session, uris, null) { done, total, _ -> _busy.value = "Adding media… ${minOf(done + 1, total)} of $total" }
            } catch (e: Exception) {
                sessions.discard(created.id)
                repository.delete(created.id)
                throw e
            }
            if (report.inOrder.isEmpty()) {
                sessions.discard(created.id)
                repository.delete(created.id)
                _message.value = "No project was created: none of the picked files can be used.\n" +
                    report.failures.joinToString("\n") { "• ${it.name}: ${it.reason}" }
                return@run
            }
            val choice = AutoFormat.forNewProject(defaults, report.inOrder)
            session.setInitialSettings(choice.settings)
            val sources = report.inOrder.map { MediaSource(it.id, it.type, it.metadata.durationUs, it.hasUsableAudio) }
            val placed = session.edit { t -> ClipPlacement.addSequence(t, session.frameMath, sources, 0) }
            // Files that couldn't be used are listed when the editor opens; the project keeps the rest.
            val failures = report.failures + listOfNotNull((placed as? EditResult.Rejected)?.let { ImportFailure("Timeline", it.reason) })
            if (failures.isNotEmpty()) library.leaveReport(created.id, report.copy(duplicates = emptyList(), failures = failures))
            session.flush()
            VLog.i(TAG, "New project ${created.id} from ${report.inOrder.size} item(s): ${choice.settings.resolution} at ${choice.settings.frameRate.label} fps")
            _openProject.tryEmit(created.id)
        }
    }

    /**
     * New project from a colour only (PRJ-22, PRJ-23): [choice]'s shape at 1080p (for 9:16 that is 1080 × 1920) and
     * 30 fps, with a 5 s colour clip of [NewProjectChoice.background] on the main track (CapCut-style: it can be trimmed,
     * stretched or deleted; media added later goes after it). The editor opens. Refused for Original, which needs a video
     * or photo to take its shape from.
     */
    fun createWithColour(choice: NewProjectChoice, folder: String?, now: Date = Date()) {
        if (choice.original) {
            _message.value = "Pick a shape first: Original takes the shape of a video or photo, and this project starts without one."
            return
        }
        run("Creating project…") {
            rememberChoice(choice)
            val created = repository.create(defaultName(now), choice.base(), folder)
            val session = when (val r = sessions.open(created.id)) {
                is OpenResult.Opened -> r.session
                is OpenResult.Failed -> { repository.delete(created.id); error(r.message) }
            }
            val placed = session.edit { t -> ColorClips.add(t, session.frameMath, choice.background, 0) }
            if (placed is EditResult.Rejected) {
                sessions.discard(created.id)
                repository.delete(created.id)
                error(placed.reason)
            }
            session.flush()
            VLog.i(TAG, "New colour project ${created.id}: ${created.settings.resolution}, colour clip ${com.vedit.core.model.CanvasColor.toHex(choice.background)}")
            _openProject.tryEmit(created.id)
        }
    }

    /** The sheet starts from the last shape and colour used. */
    private suspend fun rememberChoice(choice: NewProjectChoice) {
        if (choice.original) settingsRepository.setDefaultOriginal() else settingsRepository.setDefaultAspect(choice.aspect)
        settingsRepository.setDefaultBackground(choice.background)
    }

    fun rename(p: ProjectEntity, name: String) = run("Renaming…") { repository.rename(p.id, name) }

    fun duplicate(p: ProjectEntity, name: String) = run("Duplicating…") {
        repository.duplicate(p.id, name)
        _message.value = "Created \"$name\"."
    }

    fun delete(p: ProjectEntity) = run("Deleting…") {
        sessions.discard(p.id)
        repository.delete(p.id)
        _message.value = "Deleted \"${p.name}\". Your media files were not touched."
    }

    fun setFolder(p: ProjectEntity, folder: String?) = run("Moving…") { repository.setFolder(p.id, folder) }

    fun exportVedit(p: ProjectEntity, target: Uri) = run("Exporting \"${p.name}\"…") {
        val out = context.contentResolver.openOutputStream(target, "wt") ?: error("The chosen location cannot be written.")
        out.use { repository.exportVedit(p.id, it) }
        _message.value = "Exported \"${p.name}\" as a .vedit file (project and thumbnails; media files are not included)."
    }

    fun importVedit(source: Uri) = run("Importing project…") {
        val input = context.contentResolver.openInputStream(source) ?: error("The chosen file cannot be read.")
        val result = input.use { repository.importVedit(it) }
        _message.value = if (result.importedAsCopy) {
            "This project already exists, so it was imported as a copy: \"${result.manifest.name}\"."
        } else {
            "Imported \"${result.manifest.name}\"."
        }
    }

    /** The file name a document provider reports for [uri], or null if it reports none. */
    suspend fun displayName(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        } catch (e: Exception) {
            VLog.w(TAG, "No display name for an incoming file: ${e.message}")
            null
        }
    }

    fun openRecovery(offer: RecoveryOffer) {
        recoveryRepository.dismiss(offer.projectId)
        _openProject.tryEmit(offer.projectId)
    }

    fun dismissRecovery(offer: RecoveryOffer) = recoveryRepository.dismiss(offer.projectId)

    /** Runs a project operation with progress, after saving and closing any open project. */
    private fun run(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = label
            try {
                sessions.close()
                block()
            } catch (e: Exception) {
                VLog.e(TAG, "$label failed", e)
                _message.value = e.message ?: e.javaClass.simpleName
            } finally {
                _busy.value = null
            }
        }
    }

    companion object {
        private const val TAG = "ProjectsVM"

        /** Automatic project name: "Project" plus the date and time, renamed later if wanted. */
        fun defaultName(now: Date): String = "Project ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(now)}"
    }
}
