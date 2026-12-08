package com.vedit.feature.media

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.ui.ConfirmDialog
import com.vedit.core.ui.MessageDialog
import com.vedit.core.ui.ProgressDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface RelinkUi {
    val item: MediaItem?
    data class Picking(override val item: MediaItem) : RelinkUi
    data class Checking(override val item: MediaItem) : RelinkUi
    data class ConfirmMismatch(override val item: MediaItem, val check: RelinkCheck.Mismatch) : RelinkUi
    data class Failed(val message: String) : RelinkUi { override val item: MediaItem? = null }
}

/**
 * Relinking a missing file (MED-10): pick the file again, compare its fingerprint, warn on a mismatch
 * (with override), then point the project at it. Shared by Project › Media and the editor's offline-clip
 * notice. Videos and photos are picked in the photo picker (links that survive renames), audio in the
 * files app. [onRelinked] gets the item and the message for the owner.
 */
class RelinkFlow(
    private val library: MediaLibrary,
    private val scope: CoroutineScope,
    private val session: () -> ProjectSession?,
    private val onRelinked: (MediaItem, String) -> Unit,
) {
    private val _state = MutableStateFlow<RelinkUi?>(null)
    val state: StateFlow<RelinkUi?> = _state.asStateFlow()

    fun start(item: MediaItem) { _state.value = RelinkUi.Picking(item) }

    fun picked(uri: Uri?) {
        val current = _state.value as? RelinkUi.Picking ?: return
        if (uri == null) { _state.value = null; return }
        _state.value = RelinkUi.Checking(current.item)
        scope.launch {
            when (val check = library.checkRelink(current.item, uri)) {
                is RelinkCheck.Match -> apply(current.item, check.candidate, check)
                is RelinkCheck.Mismatch -> _state.value = RelinkUi.ConfirmMismatch(current.item, check)
                is RelinkCheck.Unusable -> _state.value = RelinkUi.Failed("The chosen file cannot be used: ${check.reason}")
            }
        }
    }

    fun confirmMismatch() {
        val ui = _state.value as? RelinkUi.ConfirmMismatch ?: return
        scope.launch { apply(ui.item, ui.check.candidate, ui.check) }
    }

    fun dismiss() { _state.value = null }

    private suspend fun apply(item: MediaItem, uri: Uri, check: RelinkCheck) {
        val s = session() ?: return
        val probe = when (check) {
            is RelinkCheck.Match -> check.probe
            is RelinkCheck.Mismatch -> check.probe
            is RelinkCheck.Unusable -> return
        }
        library.applyRelink(s, item, uri, probe).fold(
            onSuccess = { changes ->
                _state.value = null
                val base = if (check is RelinkCheck.Match) "\"${item.displayName}\" relinked: the file matches." else "\"${item.displayName}\" relinked to a different file."
                onRelinked(item, base + RelinkMessages.describe(changes, s.frameMath))
            },
            onFailure = { _state.value = RelinkUi.Failed(it.message ?: "Relink failed") },
        )
    }
}

/** The pickers and dialogs of a [RelinkFlow]; put it once on any screen that starts relinks. */
@Composable
fun RelinkHost(flow: RelinkFlow) {
    val relink by flow.state.collectAsStateWithLifecycle()
    val pickDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> flow.picked(uri) }
    val pickVisual = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? -> flow.picked(uri) }
    LaunchedEffect(relink) {
        val r = relink
        if (r is RelinkUi.Picking) when (r.item.type) {
            MediaType.VIDEO -> pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            MediaType.IMAGE -> pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            MediaType.AUDIO -> pickDocument.launch(PickAudioFiles.TYPES)
        }
    }
    when (val r = relink) {
        is RelinkUi.Checking -> ProgressDialog("Checking file", "Comparing the chosen file with \"${r.item.displayName}\"…")
        is RelinkUi.ConfirmMismatch -> ConfirmDialog(
            "This looks like a different file",
            "The chosen file does not match \"${r.item.displayName}\":\n\n" + r.check.differences.joinToString("\n") { "• $it" } +
                "\n\nRelink anyway? The project will use the chosen file and its details.",
            "Relink anyway", onConfirm = flow::confirmMismatch, onDismiss = flow::dismiss,
        )
        is RelinkUi.Failed -> MessageDialog("Relink failed", r.message, flow::dismiss)
        else -> Unit
    }
}
