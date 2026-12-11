package com.vedit.feature.effects

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.model.effect.EffectDef
import com.vedit.core.model.effect.EffectDocs
import com.vedit.engine.render.RenderSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

const val TRY_ON_PREVIEW = "Effect on your video"
const val TRY_ON_CLOSE = "Back to the sample"

/**
 * One effect in Effects Studio: a large preview (the sample scene, or the picked video with the effect), its group,
 * one-line description and settings, a bookmark button, "Try on my video" and "Add to project".
 */
@Composable
internal fun EffectDetail(vm: EffectsStudioViewModel, def: EffectDef, bookmarked: Boolean, picker: VideoPicker, onOpenEditor: () -> Unit) {
    val tryOn by vm.tryOn.collectAsStateWithLifecycle()
    val pick = picker { vm.tryOn(it) }
    Column(Modifier.fillMaxSize().testTag(STUDIO_DETAIL_TAG).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.5f).background(TILE_BG, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            when (val s = tryOn) {
                is TryOnState.Ready -> {
                    val snapshot = remember(s.item, def.id) { vm.snapshot(s.item, def.id) }
                    snapshot.fold(
                        { TryOnSurface(vm, it) },
                        { Text("Can't preview: ${it.message}", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) },
                    )
                }
                TryOnState.Reading -> CircularProgressIndicator()
                else -> MovingTile(vm, def)
            }
        }
        when (val s = tryOn) {
            is TryOnState.Ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("\"${s.item.displayName}\" with ${def.name}. Only the picture plays; the file isn't added anywhere.",
                    Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = vm::clearTryOn, modifier = Modifier.heightIn(min = 48.dp)) { Text(TRY_ON_CLOSE) }
            }
            is TryOnState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            else -> Unit
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(def.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(def.group.label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.IconButton(onClick = { vm.toggleBookmark(def) }, modifier = Modifier.size(48.dp)) {
                Icon(if (bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, contentDescription = if (bookmarked) "Remove bookmark" else "Bookmark")
            }
        }
        Text(def.description, fontSize = 15.sp)
        Text("Settings", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        for (s in def.settings) Text("• ${EffectDocs.describe(s)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (def.flashing) Text("Flashes at most 3 times a second at any setting.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = pick, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(TRY_ON_BUTTON) }
            Button(onClick = { vm.addToProject(def, onOpenEditor) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(ADD_TO_PROJECT_BUTTON) }
        }
    }
}

/** The picked video or photo with the effect, drawn by the editor's renderer and looping on the frame clock. */
@Composable
private fun TryOnSurface(vm: EffectsStudioViewModel, snapshot: RenderSnapshot) {
    val player = remember { vm.player() }
    val status by player.status.collectAsStateWithLifecycle()
    val duration = TryOn.durationUs(snapshot).coerceAtLeast(1)
    Box(Modifier.fillMaxSize().semantics { contentDescription = TRY_ON_PREVIEW }) {
        AndroidView(factory = { ctx -> SurfaceView(ctx).apply { holder.addCallback(TryOnHolder(player)) } }, modifier = Modifier.fillMaxSize())
        val problem = status.error ?: status.problems.firstOrNull()?.let { "Can't show \"${it.mediaName}\": ${it.reason}" }
        if (problem != null) {
            Text(problem, Modifier.align(Alignment.TopStart).padding(6.dp).background(Color.Black.copy(alpha = 0.7f)).padding(4.dp),
                color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
    }
    // Wall-clock time on a background dispatcher, not the frame clock: the renderer paces itself (the newest
    // request wins) and nothing that waits for the screen to settle is held up.
    LaunchedEffect(snapshot) {
        withContext(Dispatchers.Default) {
            val start = System.nanoTime()
            while (true) {
                player.show(snapshot, ((System.nanoTime() - start) / 1000) % duration)
                delay(FRAME_MS)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { player.detach() } }
}

private class TryOnHolder(private val player: TryOnPlayer) : SurfaceHolder.Callback {
    private var attached = false
    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (attached) player.resize(width, height) else player.attach(holder.surface, width, height)
        attached = true
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        attached = false
        player.detach()
    }
}

/** About 60 requests a second; the renderer draws the newest. */
private const val FRAME_MS = 16L
