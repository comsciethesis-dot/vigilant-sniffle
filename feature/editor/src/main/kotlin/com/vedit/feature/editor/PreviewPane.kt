package com.vedit.feature.editor

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.Resolution

/**
 * The live preview (PRV-01): a SurfaceView at the project's aspect ratio, fitted and centred in a
 * black area, which the GL compositor draws into. Notices say what can't be shown or heard at the
 * playhead and why (DEV-04, MED-09); a small badge says when playback can't keep up.
 */
@Composable
fun PreviewPane(vm: EditorViewModel, canvas: Resolution, modifier: Modifier = Modifier) {
    val status by vm.previewStatus.collectAsStateWithLifecycle()
    val notices by vm.previewNotices.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    Box(modifier.background(Color.Black).semantics { contentDescription = "Preview" }, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx -> SurfaceView(ctx).apply { holder.addCallback(PreviewSurface(vm)) } },
            modifier = Modifier.aspectRatio(canvas.width.toFloat() / canvas.height),
        )
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (n in notices.take(MAX_NOTICES)) Badge(n, MaterialTheme.colorScheme.error)
            if (notices.size > MAX_NOTICES) Badge("…and ${notices.size - MAX_NOTICES} more", MaterialTheme.colorScheme.error)
        }
        if (playing && status.cantKeepUp) Badge("Preview can't keep up", Color(0xFFFFD54F), Modifier.align(Alignment.BottomEnd).padding(6.dp))
        if (status.toneMapped) Badge("HDR shown as SDR", Color(0xFFB0BEC5), Modifier.align(Alignment.BottomStart).padding(6.dp))
    }
}

@Composable
private fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, modifier.background(Color.Black.copy(alpha = 0.65f), MaterialTheme.shapes.extraSmall).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = color, maxLines = 3,
    )
}

private const val MAX_NOTICES = 3

/** Hands the SurfaceView's surface to the renderer while it exists. */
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
