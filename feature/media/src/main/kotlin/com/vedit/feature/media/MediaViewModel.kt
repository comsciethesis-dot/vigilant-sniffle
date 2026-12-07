package com.vedit.feature.media

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSession
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.model.MediaBin
import com.vedit.core.model.MediaItem
import com.vedit.core.model.VLog
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class ImportProgress(val done: Int, val total: Int)

data class MediaUiState(
    val projectId: String? = null,
    val all: List<MediaItem> = emptyList(),
    val visible: List<MediaItem> = emptyList(),
    val bins: List<MediaBin> = emptyList(),
    val query: MediaQuery = MediaQuery(),
    val missing: Map<String, String> = emptyMap(),
    val checkingMissing: Boolean = false,
    val thumbVersion: Int = 0,
)

/** Media bin of the open project. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MediaViewModel @Inject constructor(
    private val sessions: ProjectSessionManager,
    private val library: MediaLibrary,
    private val repository: ProjectRepository,
) : ViewModel() {
    private val query = MutableStateFlow(MediaQuery())
    private val missing = MutableStateFlow<Map<String, String>>(emptyMap())
    private val checking = MutableStateFlow(false)
    private val thumbVersion = MutableStateFlow(0)

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()
    private val _importReport = MutableStateFlow<ImportReport?>(null)
    val importReport: StateFlow<ImportReport?> = _importReport.asStateFlow()
    private val _relink = MutableStateFlow<RelinkUi?>(null)
    val relink: StateFlow<RelinkUi?> = _relink.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val session: StateFlow<ProjectSession?> = sessions.current

    val state: StateFlow<MediaUiState> = session.flatMapLatest { s ->
        if (s == null) flowOf(MediaUiState())
        else combine(s.manifest, query, missing, checking, thumbVersion) { m, q, miss, chk, tv ->
            MediaUiState(m.id, m.media, q.apply(m.media, miss.keys), m.bins, q, miss, chk, tv)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MediaUiState())

    init {
        // Missing-media detection whenever a project is opened (MED-09), then thumbnails for what is available.
        viewModelScope.launch {
            session.filterNotNull().map { it.id }.distinctUntilChanged().collect { recheck() }
        }
    }

    fun recheck() {
        val s = session.value ?: return
        viewModelScope.launch {
            checking.value = true
            val items = s.manifest.value.media
            val found = library.findMissing(items)
            missing.value = found
            checking.value = false
            if (found.isNotEmpty()) VLog.w(TAG, "${found.size} media missing in ${s.id}")
            if (library.ensureThumbnails(s.id, items, found.keys) > 0) thumbVersion.update { it + 1 }
        }
    }

    fun setQuery(transform: (MediaQuery) -> MediaQuery) = query.update(transform)

    fun import(uris: List<Uri>) {
        val s = session.value ?: return
        if (uris.isEmpty()) return
        val bin = (query.value.bin as? BinSelection.Bin)?.id
        viewModelScope.launch {
            _importProgress.value = ImportProgress(0, uris.size)
            val report = try {
                library.import(s, uris, bin) { done, total, _ -> _importProgress.value = ImportProgress(done, total) }
            } catch (e: Exception) {
                VLog.e(TAG, "Import failed", e)
                ImportReport(emptyList(), emptyList(), listOf(ImportFailure("Import", e.message ?: e.javaClass.simpleName)))
            }
            _importProgress.value = null
            _importReport.value = report
            thumbVersion.update { it + 1 }
        }
    }

    fun dismissReport() { _importReport.value = null }
    fun dismissMessage() { _message.value = null }

    fun toggleFavorite(item: MediaItem) = session.value?.update { m ->
        m.copy(media = m.media.map { if (it.id == item.id) it.copy(favorite = !it.favorite) else it })
    }

    fun moveToBin(item: MediaItem, binId: String?) = session.value?.update { m ->
        m.copy(media = m.media.map { if (it.id == item.id) it.copy(binId = binId) else it })
    }

    /** Creates a bin and, if [moveItem] is given, moves that item into it in the same edit. */
    fun createBin(name: String, moveItem: MediaItem?) = session.value?.update { m ->
        val bin = MediaBin(UUID.randomUUID().toString(), name.trim())
        m.copy(bins = m.bins + bin, media = m.media.map { if (it.id == moveItem?.id) it.copy(binId = bin.id) else it })
    }

    fun renameBin(bin: MediaBin, name: String) = session.value?.update { m ->
        m.copy(bins = m.bins.map { if (it.id == bin.id) it.copy(name = name.trim()) else it })
    }

    /** Deletes a bin; its media stay in the project, outside any bin. */
    fun deleteBin(bin: MediaBin) {
        session.value?.update { m ->
            m.copy(bins = m.bins.filterNot { it.id == bin.id }, media = m.media.map { if (it.binId == bin.id) it.copy(binId = null) else it })
        }
        if (query.value.bin == BinSelection.Bin(bin.id)) query.update { it.copy(bin = BinSelection.All) }
    }

    fun remove(item: MediaItem) {
        val s = session.value ?: return
        viewModelScope.launch {
            library.remove(s, item).fold(
                onSuccess = {
                    missing.update { it - item.id }
                    _message.value = "Removed \"${item.displayName}\" from the project. The file itself was not changed."
                },
                onFailure = { _message.value = it.message },
            )
        }
    }

    fun startRelink(item: MediaItem) { _relink.value = RelinkUi.Picking(item) }

    fun relinkPicked(uri: Uri?) {
        val current = _relink.value as? RelinkUi.Picking ?: return
        if (uri == null) { _relink.value = null; return }
        _relink.value = RelinkUi.Checking(current.item)
        viewModelScope.launch {
            when (val check = library.checkRelink(current.item, uri)) {
                is RelinkCheck.Match -> applyRelink(current.item, check.candidate, check)
                is RelinkCheck.Mismatch -> _relink.value = RelinkUi.ConfirmMismatch(current.item, check)
                is RelinkCheck.Unusable -> _relink.value = RelinkUi.Failed("The chosen file cannot be used: ${check.reason}")
            }
        }
    }

    fun confirmMismatch() {
        val ui = _relink.value as? RelinkUi.ConfirmMismatch ?: return
        viewModelScope.launch { applyRelink(ui.item, ui.check.candidate, ui.check) }
    }

    fun dismissRelink() { _relink.value = null }

    private suspend fun applyRelink(item: MediaItem, uri: Uri, check: RelinkCheck) {
        val s = session.value ?: return
        val probe = when (check) {
            is RelinkCheck.Match -> check.probe
            is RelinkCheck.Mismatch -> check.probe
            is RelinkCheck.Unusable -> return
        }
        library.applyRelink(s, item, uri, probe).fold(
            onSuccess = { changes ->
                missing.update { it - item.id }
                thumbVersion.update { it + 1 }
                _relink.value = null
                val base = if (check is RelinkCheck.Match) "\"${item.displayName}\" relinked: the file matches." else "\"${item.displayName}\" relinked to a different file."
                _message.value = base + RelinkMessages.describe(changes, s.frameMath)
            },
            onFailure = { _relink.value = RelinkUi.Failed(it.message ?: "Relink failed") },
        )
    }

    fun thumbnailFile(item: MediaItem): File? = state.value.projectId?.let { repository.thumbnailFile(it, item.id) }

    private companion object {
        const val TAG = "MediaVM"
    }
}

sealed interface RelinkUi {
    val item: MediaItem?
    data class Picking(override val item: MediaItem) : RelinkUi
    data class Checking(override val item: MediaItem) : RelinkUi
    data class ConfirmMismatch(override val item: MediaItem, val check: RelinkCheck.Mismatch) : RelinkUi
    data class Failed(val message: String) : RelinkUi { override val item: MediaItem? = null }
}
