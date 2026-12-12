package com.vedit.core.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A moving tile: [frames] shown one after another, [frameMs] apart, looping, while it is composed (in a lazy grid,
 * while it is on screen). Wall-clock time, not the frame clock, so the tiles keep moving without holding up
 * anything that waits for the screen to settle. The current frame is in the state description, for tests.
 */
@Composable
fun CyclingFrames(frames: List<Bitmap>, frameMs: Long, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    if (frames.isEmpty()) return
    var index by remember(frames) { mutableIntStateOf(0) }
    LaunchedEffect(frames) {
        if (frames.size <= 1) return@LaunchedEffect
        // The clock runs on a background thread and only posts each step to the main thread, so the frame index is
        // always written there: resuming the effect from the background thread could otherwise run a recomposition
        // on that thread (seen in a Robolectric run as CalledFromWrongThreadException).
        val main = Handler(Looper.getMainLooper())
        withContext(Dispatchers.Default) {
            while (true) {
                delay(frameMs)
                main.post { index = (index + 1) % frames.size }
            }
        }
    }
    val i = index.coerceIn(0, frames.lastIndex)
    Image(frames[i].asImageBitmap(), contentDescription = null, contentScale = contentScale, modifier = modifier.semantics { stateDescription = "frame $i" })
}
