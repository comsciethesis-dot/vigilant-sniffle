package com.vedit.feature.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale

/** What a detection model found in a photo (AI-07): the photo with a box around each find, and the list. */
@Composable
fun DetectionTrialCard(trial: DetectionTrial, onClose: () -> Unit) {
    val d = trial.detections
    val image = remember(trial.photo) { trial.photo.asImageBitmap() }
    val color = MaterialTheme.colorScheme.primary
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("${d.modelName}: ${d.boxes.size} found", style = MaterialTheme.typography.titleSmall)
            Box(Modifier.fillMaxWidth().aspectRatio(trial.photo.width.toFloat() / trial.photo.height).padding(vertical = 8.dp)
                .semantics { contentDescription = "Photo with ${d.boxes.size} boxes" }) {
                Image(image, contentDescription = null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                Canvas(Modifier.matchParentSize()) {
                    for (b in d.boxes) {
                        drawRect(color, Offset(b.left * size.width, b.top * size.height), Size((b.right - b.left) * size.width, (b.bottom - b.top) * size.height), style = Stroke(3.dp.toPx()))
                    }
                }
            }
            if (d.boxes.isEmpty()) Text("Nothing was found above the model's score threshold.", style = MaterialTheme.typography.bodySmall)
            d.boxes.forEach { b -> Text("${b.label} ${String.format(Locale.ROOT, "%.0f%%", b.score * 100)}", style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = onClose, Modifier.heightIn(min = 48.dp)) { Text("Close") }
        }
    }
}
