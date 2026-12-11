package com.vedit.feature.editor

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.Resolution
import com.vedit.engine.render.PreviewStatus
import com.vedit.engine.render.plan.CanvasPlacement

/** Shown while a transition plays with one side held still to keep up (FX-08); the export plays both sides. */
const val TRANSITION_SIMPLIFIED = "Transition preview simplified · export is full"

/**
 * The live preview (PRV-01): a SurfaceView filling the whole preview area, into which the GL compositor
 * draws the canvas fit and centred ([CanvasPlacement]) over black. When the area changes size (divider,
 * rotation, full screen) the surface follows it and the renderer redraws the current frame at once.
 * Notices say what can't be shown or heard at the playhead and why (DEV-04, MED-09); a small badge
 * says when playback can't keep up.
 */
@Composable
fun PreviewPane(vm: EditorViewModel, canvas: Resolution, modifier: Modifier = Modifier, editable: Boolean = true) {
    val status by vm.previewStatus.collectAsStateWithLifecycle()
    val notices by vm.previewNotices.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val offline by vm.offline.collectAsStateWithLifecycle()
    var area by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    Box(
        modifier.background(Color.Black).onSizeChanged { area = it }.semantics { contentDescription = "Preview" },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx -> SurfaceView(ctx).apply { holder.addCallback(PreviewSurface(vm)) } },
            modifier = Modifier.fillMaxSize(),
        )
        // Where the canvas is drawn: the same placement the renderer uses, for accessibility and tests.
        val rect = CanvasPlacement.fit(area.width, area.height, canvas.width, canvas.height)
        with(density) {
            Box(
                Modifier.align(Alignment.TopStart).offset { IntOffset(rect.left, rect.top) }
                    .size(rect.width.toDp(), rect.height.toDp()).semantics { contentDescription = "Canvas ${canvas.width}×${canvas.height}" },
            )
        }
        if (editable) PreviewGestureLayer(vm, canvas, rect)
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // A compact banner at the top; only its Relink button takes touches, so the rest of the
            // preview stays usable (owner request, Part B).
            offline?.let { o -> OfflineBanner(o) { vm.pause(); vm.relink.start(o.item) } }
            for (n in notices.take(MAX_NOTICES)) Badge(n, MaterialTheme.colorScheme.error)
            if (notices.size > MAX_NOTICES) Badge("…and ${notices.size - MAX_NOTICES} more", MaterialTheme.colorScheme.error)
        }
        if (playing && status.cantKeepUp) Badge("Preview can't keep up", Color(0xFFFFD54F), Modifier.align(Alignment.BottomEnd).padding(6.dp))
        else if (playing && status.simplified) Badge(TRANSITION_SIMPLIFIED, Color(0xFFB0BEC5), Modifier.align(Alignment.BottomEnd).padding(6.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (status.toneMapped) Badge("HDR shown as SDR", Color(0xFFB0BEC5))
            PerformanceBadges(vm)
        }
        // Settings › Show preview speed: a Compose label over the preview, never drawn into the picture or an export.
        if (vm.showPreviewSpeed.collectAsStateWithLifecycle().value) PreviewSpeed(vm, playing, status, Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

/**
 * Rendering status (PRV-10): the preview's measured frames per second (read twice a second), the size frames are
 * composed at when below full (PRV-07), pictures from proxies (PRV-08) and frames dropped in the last second.
 */
@Composable
private fun PreviewSpeed(vm: EditorViewModel, playing: Boolean, status: PreviewStatus, modifier: Modifier) {
    val fps by produceState(0, playing) {
        while (true) {
            value = vm.playback.framesPerSecond()
            // Wall-clock wait off the frame clock, like the moving tiles: nothing waiting for the screen to settle is held up.
            withContext(Dispatchers.Default) { delay(PREVIEW_SPEED_MS) }
        }
    }
    Badge(RenderingStatus.label(playing, fps, status.renderScale, status.proxied, status.droppedPerSecond), Color.White,
        modifier.semantics { contentDescription = PREVIEW_SPEED_TAG })
}

/** The offline-file notice (MED-09): one line saying a file is offline, its name, and a Relink button. */
@Composable
private fun OfflineBanner(o: OfflineNotice, onRelink: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.8f), MaterialTheme.shapes.small)
            .semantics(mergeDescendants = false) { contentDescription = OFFLINE_BANNER_DESCRIPTION }.padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.LinkOff, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(OfflineNotice.MESSAGE, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val where = if (o.atPlayhead) "" else " (elsewhere on the timeline)"
            val more = if (o.others > 0) " · ${o.others} more offline" else ""
            Text("\"${o.item.displayName}\"$where$more", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onRelink, Modifier.heightIn(min = 48.dp)) { Text("Relink") }
    }
}

@Composable
internal fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, modifier.background(Color.Black.copy(alpha = 0.65f), MaterialTheme.shapes.extraSmall).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = color, maxLines = 3,
    )
}

private const val MAX_NOTICES = 3
private const val PREVIEW_SPEED_MS = 500L
const val PREVIEW_SPEED_TAG = "Preview speed"
const val OFFLINE_BANNER_DESCRIPTION = "Offline file"

/**
 * Hands the SurfaceView's surface to the renderer while it exists. The surface's buffer follows the
 * view's size; every size change goes to the renderer, which redraws straight away.
 */
private class PreviewSurface(private val vm: EditorViewModel) : SurfaceHolder.Callback {
    private var attached = false
    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (attached) vm.resizePreview(width, height) else vm.attachPreview(holder.surface, width, height)
        attached = true
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        attached = false
        vm.detachPreview()
    }
}
