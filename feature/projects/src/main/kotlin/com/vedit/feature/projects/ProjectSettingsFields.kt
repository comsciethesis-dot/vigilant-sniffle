package com.vedit.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.CanvasColor
import com.vedit.core.model.FrameRate
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.Resolution

/** Aspect ratio, resolution, frame rate and canvas colour pickers (PRJ-01, PRJ-11, SET-01, PRJ-22). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectSettingsFields(settings: ProjectSettings, onChange: (ProjectSettings) -> Unit, modifier: Modifier = Modifier) {
    val shortSide = settings.resolution.shortSide
    Column(modifier) {
        Label("Aspect ratio")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.originalAspect,
                onClick = { onChange(settings.copy(originalAspect = true)) },
                label = { Text("Original") },
            )
            AspectRatio.PRESETS.forEach { a ->
                FilterChip(
                    selected = !settings.originalAspect && settings.aspectRatio == a,
                    onClick = { onChange(ProjectSettings.of(a, shortSide, settings.frameRate, backgroundColor = settings.backgroundColor)) },
                    label = { Text(aspectLabel(a)) },
                )
            }
        }
        if (settings.originalAspect) {
            Text(
                "Original: the canvas takes the shape of the first video or photo you add.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Label("Resolution")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Resolution.SHORT_SIDE_PRESETS.forEach { s ->
                FilterChip(
                    selected = shortSide == s,
                    onClick = { onChange(ProjectSettings.of(settings.aspectRatio, s, settings.frameRate, settings.originalAspect, settings.backgroundColor)) },
                    label = { Text(Resolution.shortSideLabel(s)) },
                )
            }
        }
        Text(
            "Output size: ${settings.resolution.label}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Label("Frame rate")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FrameRate.PRESETS.forEach { f ->
                FilterChip(
                    selected = settings.frameRate == f,
                    onClick = { onChange(settings.copy(frameRate = f)) },
                    label = { Text("${f.label} fps") },
                )
            }
        }
        Label("Background colour")
        Text(
            "Shows wherever the canvas is empty (no clip, or a clip made smaller), in the preview and the export.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CanvasColourPicker(settings.backgroundColor, { onChange(settings.copy(backgroundColor = CanvasColor.opaque(it))) })
    }
}

fun aspectLabel(a: AspectRatio): String = when (a) {
    AspectRatio.LANDSCAPE_16_9 -> "16:9 landscape"
    AspectRatio.PORTRAIT_9_16 -> "9:16 portrait"
    AspectRatio.SQUARE_1_1 -> "1:1 square"
    AspectRatio.PORTRAIT_4_5 -> "4:5 portrait"
    AspectRatio.STANDARD_4_3 -> "4:3"
    AspectRatio.CINEMA_21_9 -> "21:9 cinema"
    else -> a.label
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
}
