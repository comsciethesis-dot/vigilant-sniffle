package com.vedit.feature.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Button
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.ai.runtime.AiJobState
import com.vedit.core.model.Formatting
import com.vedit.core.model.ai.Accelerator
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiRuntime
import com.vedit.core.model.ai.AiTask
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.EmptyState
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.InfoBanner
import com.vedit.core.ui.SectionHeader
import com.vedit.core.ui.TextInputDialog

/** What the owner can do on AI Studio; the screen itself holds no logic, so tests drive it with a stand-in. */
interface AiStudioActions {
    fun pickFiles()
    fun cancel(jobId: String)
    fun dismiss(jobId: String)
    fun testLoad(id: String)
    fun verify(id: String)
    fun rename(id: String, name: String)
    fun remove(id: String)
    fun makeDefault(m: AiModelManifest)
    /** AI-09: run a picture model on the CPU or the GPU. */
    fun setAccelerator(id: String, accelerator: Accelerator)
    /** AI-07: pick a photo and show what detection model [id] finds in it. */
    fun tryOnPhoto(id: String)
    fun closeTrial()
}

/** AI Studio (UI-08) in the bottom navigation: the models this phone has for AI tools, and importing more (AI-01). */
@Composable
fun AiStudioScreen(viewModel: AiStudioViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> -> viewModel.import(uris) }
    var trying by remember { mutableStateOf<String?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> trying?.let { viewModel.tryOnPhoto(it, uri) } }
    val actions = remember(viewModel) {
        object : AiStudioActions {
            override fun pickFiles() = picker.launch(arrayOf("*/*"))
            override fun cancel(jobId: String) = viewModel.cancel(jobId)
            override fun dismiss(jobId: String) = viewModel.dismiss(jobId)
            override fun testLoad(id: String) { viewModel.testLoad(id) }
            override fun verify(id: String) = viewModel.verify(id)
            override fun rename(id: String, name: String) = viewModel.rename(id, name)
            override fun remove(id: String) = viewModel.remove(id)
            override fun makeDefault(m: AiModelManifest) { viewModel.makeDefault(m) }
            override fun setAccelerator(id: String, accelerator: Accelerator) = viewModel.setAccelerator(id, accelerator)
            override fun tryOnPhoto(id: String) {
                trying = id
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            override fun closeTrial() = viewModel.closeTrial()
        }
    }
    AiStudioContent(state, jobs, actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiStudioContent(state: AiStudioState, jobs: List<AiJobState>, actions: AiStudioActions) {
    var renaming by remember { mutableStateOf<AiModelManifest?>(null) }
    var removing by remember { mutableStateOf<AiModelManifest?>(null) }
    val busy = jobs.any { !it.ended }
    Scaffold(topBar = { TopAppBar(title = { Text("AI Studio") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            jobs.forEach { j -> JobCard(j, actions) }
            state.trial?.let { DetectionTrialCard(it, actions::closeTrial) }
            SectionHeader("Models")
            Note("AI runs on this phone only. Models are imported from files you have; the app never downloads anything. Speech models are sherpa-onnx models: import their .tar.bz2 archive as it is, or all of a model's files together. Picture models are MediaPipe .tflite files; the body pose model is MediaPipe's pose_landmarker .task file.")
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = actions::pickFiles, enabled = !busy) {
                    Icon(Icons.Outlined.FileOpen, contentDescription = null)
                    Text("Import model", Modifier.padding(start = 8.dp))
                }
            }
            if (!state.loading) Note("Models use ${Formatting.bytes(state.usageBytes)}. Free space: ${Formatting.bytes(state.freeBytes)}.")
            if (!state.loading && state.models.isEmpty()) {
                EmptyState(
                    Icons.Outlined.Memory, "No models yet",
                    "Supported: Silero or TEN voice activity, GTCRN or DPDFNet noise reduction, Whisper, Moonshine, SenseVoice, Paraformer, NeMo CTC and offline Zipformer speech to text, Piper (VITS), Kokoro or Kitten text to speech, and MediaPipe .tflite models: image segmenters (background removal), object and face detectors, and the MediaPipe Pose Landmarker (.task) for arm and leg effects.",
                    Modifier.padding(16.dp),
                )
            }
            AiTask.entries.forEach { task ->
                val rows = state.models.filter { it.manifest.task == task }
                if (rows.isNotEmpty()) {
                    Text(task.label, Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.titleSmall)
                    rows.forEach { ModelCard(it, busy, actions, onRename = { renaming = it.manifest }, onRemove = { removing = it.manifest }) }
                }
            }
        }
    }
    renaming?.let { m ->
        TextInputDialog("Rename model", "Name", m.name, "Rename", onConfirm = { actions.rename(m.id, it); renaming = null }, onDismiss = { renaming = null })
    }
    removing?.let { m ->
        ConfirmDialog(
            "Remove \"${m.name}\"?", "Its files (${Formatting.bytes(m.sizeBytes)}) are deleted from the app. The file you imported it from is not changed.", "Remove",
            onConfirm = { actions.remove(m.id); removing = null }, onDismiss = { removing = null }, destructive = true,
        )
    }
}

@Composable
private fun JobCard(j: AiJobState, actions: AiStudioActions) {
    when (j.status) {
        AiJobState.Status.QUEUED, AiJobState.Status.RUNNING -> Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(j.job.label, style = MaterialTheme.typography.titleSmall)
                Text(j.text, style = MaterialTheme.typography.bodySmall)
                val f = j.fraction
                if (f != null) LinearProgressIndicator(progress = { f }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                TextButton(onClick = { actions.cancel(j.job.id) }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            }
        }
        AiJobState.Status.DONE -> InfoBanner(j.message ?: "Done.", { actions.dismiss(j.job.id) }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        AiJobState.Status.FAILED -> ErrorBanner(j.message ?: "Failed.", { actions.dismiss(j.job.id) }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        AiJobState.Status.CANCELLED -> InfoBanner("${j.job.label}: cancelled. Nothing was kept.", { actions.dismiss(j.job.id) }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCard(row: ModelRow, busy: Boolean, actions: AiStudioActions, onRename: () -> Unit, onRemove: () -> Unit) {
    val m = row.manifest
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(m.name, style = MaterialTheme.typography.titleMedium)
            Text(
                "${archLabel(m.architecture)} · ${m.files.size} files · ${Formatting.bytes(m.sizeBytes)} · ${m.accelerator.label}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (m.ramMeasuredBytes != null) "Memory: about ${Formatting.bytes(m.ramMeasuredBytes!!)} (measured)" else "Memory: about ${Formatting.bytes(m.ramEstimateBytes)} (estimate until it is loaded)",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Checksum ${m.checksum.take(12)}…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            m.lastCheck?.let { c ->
                Text(c.message, style = MaterialTheme.typography.bodySmall, color = if (c.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
            row.fileProblems.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (row.othersForTask > 0) {
                Text(
                    if (row.isDefault) "Used for ${m.task.label.lowercase()}" else "Not used: another model is the default for ${m.task.label.lowercase()}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (m.task.runtime == AiRuntime.MEDIAPIPE) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Runs on", style = MaterialTheme.typography.bodySmall)
                    for (a in Accelerator.entries) {
                        FilterChip(selected = m.accelerator == a, onClick = { actions.setAccelerator(m.id, a) }, enabled = !busy, label = { Text(a.label) })
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (m.task == AiTask.FACE_DETECTION || m.task == AiTask.OBJECT_DETECTION) OutlinedButton(onClick = { actions.tryOnPhoto(m.id) }, enabled = !busy) { Text("Try on a photo") }
                OutlinedButton(onClick = { actions.testLoad(m.id) }, enabled = !busy) { Text("Check it loads") }
                OutlinedButton(onClick = { actions.verify(m.id) }, enabled = !busy) { Text("Check files") }
                if (row.othersForTask > 0 && !row.isDefault) OutlinedButton(onClick = { actions.makeDefault(m) }) { Text("Use this one") }
                TextButton(onClick = onRename, enabled = !busy) { Text("Rename") }
                TextButton(onClick = onRemove, enabled = !busy) { Text("Remove") }
            }
        }
    }
}

/** The model family in words. */
fun archLabel(arch: String): String = when (arch) {
    "silero" -> "Silero VAD"
    "ten" -> "TEN VAD"
    "gtcrn" -> "GTCRN"
    "dpdfnet" -> "DPDFNet"
    "transducer" -> "Zipformer transducer"
    "whisper" -> "Whisper"
    "moonshine" -> "Moonshine"
    "sense_voice" -> "SenseVoice"
    "paraformer" -> "Paraformer"
    "nemo_ctc" -> "NeMo CTC"
    "zipformer_ctc" -> "Zipformer CTC"
    "wenet_ctc" -> "WeNet CTC"
    "vits" -> "Piper (VITS)"
    "kokoro" -> "Kokoro"
    "kitten" -> "Kitten"
    "selfie" -> "MediaPipe Selfie segmenter"
    "selfie_multiclass" -> "MediaPipe Selfie multiclass"
    "deeplab" -> "DeepLab v3"
    "hair" -> "MediaPipe Hair segmenter"
    "segmenter" -> "MediaPipe image segmenter"
    "efficientdet" -> "EfficientDet-Lite"
    "object_detector" -> "MediaPipe object detector"
    "blaze_face" -> "BlazeFace"
    else -> arch
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
