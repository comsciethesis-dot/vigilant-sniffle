package com.vedit.feature.media

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.model.Formatting
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.ui.ErrorState
import com.vedit.core.ui.LoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import javax.inject.Inject

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class MediaPreviewViewModel @Inject constructor(
    savedState: SavedStateHandle,
    sessions: ProjectSessionManager,
) : ViewModel() {
    private val mediaId: String = checkNotNull(savedState["mediaId"])
    val item: StateFlow<MediaItem?> = sessions.current.flatMapLatest { s ->
        s?.manifest?.map { m -> m.media.firstOrNull { it.id == mediaId } } ?: flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** Single-file preview (MED-07): Media3 ExoPlayer for video and audio, a decoded bitmap for images. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewScreen(onBack: () -> Unit, viewModel: MediaPreviewViewModel = hiltViewModel()) {
    val item by viewModel.item.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item?.displayName ?: "Preview", maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val current = item
            if (current == null) {
                ErrorState("This media item is not in the open project.")
            } else {
                Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
                    MediaItemPreview(current)
                }
                Text(summary(current), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** One media file on its own: a photo, or a video or song in Media3's player (also used by the editor's media sheet). */
@Composable
fun MediaItemPreview(item: MediaItem) = when (item.type) {
    MediaType.IMAGE -> ImagePreview(item)
    MediaType.VIDEO, MediaType.AUDIO -> PlayerPreview(item)
}

private fun summary(item: MediaItem): String {
    val m = item.metadata
    return listOfNotNull(
        m.container,
        m.videoCodec,
        m.audioCodec,
        if (m.width != null && m.height != null) "${m.width}×${m.height}" else null,
        m.durationUs?.let { Formatting.durationUs(it) },
        Formatting.bytes(m.sizeBytes),
    ).joinToString(" · ")
}

@Composable
private fun ImagePreview(item: MediaItem) {
    val context = LocalContext.current
    val result by produceState<Result<Bitmap>?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(item.uri))) { decoder, info, _ ->
                    val longest = maxOf(info.size.width, info.size.height)
                    if (longest > MAX_PREVIEW_PX) {
                        val scale = MAX_PREVIEW_PX.toDouble() / longest
                        decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                    }
                }
            }
        }
    }
    when (val r = result) {
        null -> LoadingState("Loading image…")
        else -> r.fold(
            onSuccess = { Image(it.asImageBitmap(), item.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) },
            onFailure = { ErrorState("The image could not be shown: ${it.message ?: it.javaClass.simpleName}") },
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerPreview(item: MediaItem) {
    val context = LocalContext.current
    var error by remember(item.uri) { mutableStateOf<String?>(null) }
    val player = remember(item.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(Uri.parse(item.uri)))
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = "Playback failed (${e.errorCodeName}): ${e.cause?.message ?: e.message}"
                }
            })
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    val e = error
    if (e != null) {
        ErrorState(e)
    } else {
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply { this.player = player; showController(); controllerShowTimeoutMs = 0 } },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private const val MAX_PREVIEW_PX = 2048
