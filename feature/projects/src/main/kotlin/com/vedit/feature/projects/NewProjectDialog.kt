package com.vedit.feature.projects

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vedit.core.model.ProjectSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** New project: name, aspect ratio, resolution, frame rate and optional folder (PRJ-01). */
@Composable
fun NewProjectDialog(
    defaults: ProjectSettings,
    initialFolder: String?,
    onCreate: (name: String, settings: ProjectSettings, folder: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("Project ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(Date())}") }
    var folder by remember { mutableStateOf(initialFolder.orEmpty()) }
    var settings by remember { mutableStateOf(defaults) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New project") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(100) }, label = { Text("Name") }, singleLine = true,
                    isError = name.isBlank(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = folder, onValueChange = { folder = it.take(60) }, label = { Text("Folder (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ProjectSettingsFields(settings, { settings = it })
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(name.trim(), settings, folder.trim().ifEmpty { null }) }, enabled = name.isNotBlank()) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
