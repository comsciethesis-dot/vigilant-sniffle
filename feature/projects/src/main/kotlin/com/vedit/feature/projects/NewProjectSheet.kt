package com.vedit.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.AutoFormat
import com.vedit.core.model.CanvasColor
import com.vedit.core.model.Resolution

const val NEW_PROJECT_SHEET_TAG = "new-project-sheet"

/**
 * New project (PRJ-01, PRJ-22, PRJ-23), full screen: the canvas shape, then either the photo picker ([onPickMedia]: the
 * project is made from the picks, on a black canvas) or a colour and [onColourOnly]: a project whose timeline starts with
 * a 5 s colour clip of that colour, for overlays and text. Starts from the last choice; closing it creates nothing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewProjectSheet(initial: NewProjectChoice, onPickMedia: (NewProjectChoice) -> Unit, onColourOnly: (NewProjectChoice) -> Unit, onDismiss: () -> Unit) {
    var choice by remember { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            modifier = Modifier.fillMaxSize().testTag(NEW_PROJECT_SHEET_TAG),
            topBar = {
                TopAppBar(
                    title = { Text("New project") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Close new project") } },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                CanvasPreview(choice)
                Label("Shape")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = choice.original, onClick = { choice = choice.copy(original = true) }, label = { Text("Original") })
                    AspectRatio.PRESETS.forEach { a ->
                        FilterChip(
                            selected = !choice.original && choice.aspect == a,
                            onClick = { choice = choice.copy(aspect = a, original = false) },
                            label = { Text(aspectLabel(a)) },
                        )
                    }
                }
                Text(
                    if (choice.original) "Original: the canvas takes the shape of the first video or photo you add."
                    else "Size: ${Resolution.forAspect(choice.aspect, AutoFormat.FALLBACK_SHORT_SIDE).label} (a first video sets 720p to 4K).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { onPickMedia(choice) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 16.dp)) {
                    Text("Add videos and photos")
                }
                Label("Or start with a colour")
                Text(
                    "A 5-second colour clip on the timeline. You can trim, stretch or delete it, and videos and photos you add go after it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CanvasColourPicker(choice.background, { choice = choice.copy(background = it) }, Modifier.padding(top = 4.dp))
                OutlinedButton(
                    onClick = { onColourOnly(choice) }, enabled = !choice.original,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp),
                ) { Text("Start with this colour") }
                if (choice.original) {
                    Text(
                        "To start with a colour, pick a shape such as 9:16 portrait.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(Modifier.height(24.dp))
            }
        }
    }
}

/** The canvas at its shape (portrait for Original), filled with the colour. */
@Composable
private fun CanvasPreview(choice: NewProjectChoice) {
    val a = if (choice.original) AspectRatio.PORTRAIT_9_16 else choice.aspect
    Box(Modifier.fillMaxWidth().height(180.dp).padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.aspectRatio(a.width.toFloat() / a.height, matchHeightConstraintsFirst = a.height >= a.width)
                .background(Color(CanvasColor.opaque(choice.background))).border(1.dp, Color.Gray)
                .semantics { contentDescription = "Canvas preview, ${CanvasColor.toHex(choice.background)}" },
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
}
