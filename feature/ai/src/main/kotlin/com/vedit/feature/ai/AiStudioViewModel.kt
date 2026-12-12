package com.vedit.feature.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.ai.runtime.AiClient
import com.vedit.ai.runtime.AiJobState
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiSource
import com.vedit.core.model.ai.AiTask
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One imported model as the Studio shows it: its manifest and what is wrong with its files, if anything. */
data class ModelRow(val manifest: AiModelManifest, val fileProblems: List<String>, val isDefault: Boolean, val othersForTask: Int)

/** What AI Studio shows. */
data class AiStudioState(
    val models: List<ModelRow> = emptyList(),
    val loading: Boolean = true,
    val usageBytes: Long = 0,
    val freeBytes: Long = 0,
    /** The last "Try on a photo" of a detection model (AI-07); null when none is shown. */
    val trial: DetectionTrial? = null,
)

/** A detection model tried on a photo: the photo (scaled down for the screen) and what was found. */
data class DetectionTrial(val photo: android.graphics.Bitmap, val detections: com.vedit.core.model.ai.Detections)

/**
 * AI Studio (UI-08): the model manager (AI-01): import from files, the checks (load, files), rename, remove, storage
 * use and the default model per task (SET-07). Every change runs as a job in the AI engine ([AiClient]); the list is
 * read again from disk when a job ends.
 */
@HiltViewModel
class AiStudioViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: AiClient,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(AiStudioState())
    val state: StateFlow<AiStudioState> = _state.asStateFlow()
    val jobs: StateFlow<List<AiJobState>> = client.jobs
    val appSettings: StateFlow<AppSettings> = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    /** URIs whose read permission was kept for an import, released when it ends. */
    private val held = mutableMapOf<String, List<Uri>>()

    init {
        refresh()
        viewModelScope.launch {
            client.ended.collect { s ->
                held.remove(s.job.id)?.forEach { u -> runCatching { context.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                refresh()
            }
        }
        viewModelScope.launch { settings.settings.collect { refresh() } }
    }

    fun refresh() {
        viewModelScope.launch {
            val defaults = settings.current().aiDefaultModels
            val next = withContext(Dispatchers.IO) {
                val store = client.models
                val all = store.list()
                val defaultIds = AiTask.entries.mapNotNull { t -> com.vedit.core.model.ai.ModelChecks.defaultFor(t, all, defaults[t])?.id }.toSet()
                _state.value.copy(
                    models = all.map { m -> ModelRow(m, store.fileProblems(m), m.id in defaultIds, all.count { it.task == m.task } - 1) },
                    loading = false,
                    usageBytes = if (store.root.isDirectory) store.usageBytes() else 0,
                    freeBytes = context.filesDir.usableSpace,
                )
            }
            _state.value = next
        }
    }

    /** Imports the files the owner picked (one archive, or all of a model's files). */
    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val sources = withContext(Dispatchers.IO) {
                uris.map { u ->
                    // Kept until the job ends, so the AI engine's process can read the files too.
                    runCatching { context.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    var name = u.lastPathSegment?.substringAfterLast('/') ?: "model"
                    var size = 0L
                    try {
                        context.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                            if (c.moveToFirst()) {
                                c.getString(0)?.let { name = it }
                                if (!c.isNull(1)) size = c.getLong(1)
                            }
                        }
                    } catch (e: Exception) {
                        VLog.w(TAG, "Couldn't read the name of $u: ${e.message}")
                    }
                    AiSource(u.toString(), name, size)
                }
            }
            val s = settings.current()
            val job = AiJob.ImportModel(client.newId(), sources, s.aiPrecision, s.aiThreads)
            held[job.id] = uris
            client.submit(job)
        }
    }

    fun testLoad(id: String) = viewModelScope.launch { client.submit(AiJob.TestLoad(client.newId(), id, settings.current().aiThreads)) }
    fun verify(id: String) = client.submit(AiJob.Verify(client.newId(), id))
    fun rename(id: String, name: String) = client.submit(AiJob.Rename(client.newId(), id, name))
    fun remove(id: String) = client.submit(AiJob.Remove(client.newId(), id))
    fun cancel(jobId: String) = client.cancel(jobId)
    fun dismiss(jobId: String) = client.dismiss(jobId)
    fun makeDefault(m: AiModelManifest) = viewModelScope.launch { settings.setAiDefaultModel(m.task, m.id) }

    /** AI-09: run picture model [id] on [accelerator]; the engine keeps the change only if the model loads and runs there. */
    fun setAccelerator(id: String, accelerator: com.vedit.core.model.ai.Accelerator) = client.submit(AiJob.SetAccelerator(client.newId(), id, accelerator))

    /** AI-07: runs detection model [modelId] on the photo at [uri] and shows the boxes it found. */
    fun tryOnPhoto(modelId: String, uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val id = client.newId()
            val out = java.io.File(context.cacheDir, "ai-results/$id.json")
            client.submit(AiJob.Detect(id, com.vedit.core.model.ai.AiImageInput(uri.toString(), uri.lastPathSegment ?: "photo"), modelId, out.path))
            val end = client.await(id)
            if (end.status != AiJobState.Status.DONE) return@launch
            client.dismiss(id)
            val trial = withContext(Dispatchers.IO) {
                try {
                    val d = com.vedit.core.model.ai.AiWire.json.decodeFromString(com.vedit.core.model.ai.Detections.serializer(), out.readText())
                    val photo = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
                        val longer = maxOf(info.size.width, info.size.height)
                        if (longer > TRIAL_SIDE) dec.setTargetSize(info.size.width * TRIAL_SIDE / longer, info.size.height * TRIAL_SIDE / longer)
                    }
                    DetectionTrial(photo, d)
                } catch (e: Exception) {
                    VLog.w(TAG, "Showing the detection result failed", e)
                    null
                } finally {
                    out.delete()
                }
            }
            _state.value = _state.value.copy(trial = trial)
        }
    }

    fun closeTrial() { _state.value = _state.value.copy(trial = null) }

    private companion object {
        const val TAG = "AiStudio"
        const val TRIAL_SIDE = 1080
    }
}
