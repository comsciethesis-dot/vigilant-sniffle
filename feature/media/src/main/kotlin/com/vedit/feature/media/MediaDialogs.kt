package com.vedit.feature.media

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vedit.core.model.Formatting
import com.vedit.core.model.MediaItem
import com.vedit.core.ui.formatDateTime
import java.util.Locale

@Composable
internal fun MediaDetailsDialog(item: MediaItem, missingReason: String?, onDismiss: () -> Unit) {
    val m = item.metadata
    val rows = buildList {
        add("Type" to item.type.label())
        add("Format" to m.container)
        m.mimeType?.let { add("MIME type" to it) }
        m.videoCodec?.let { add("Video codec" to it) }
        m.audioCodec?.let { add("Audio codec" to it) }
        m.durationUs?.let { add("Duration" to Formatting.durationUs(it)) }
        if (m.width != null && m.height != null) add("Resolution" to "${m.width}×${m.height}")
        m.frameRate?.let { add("Frame rate" to String.format(Locale.US, "%.3f fps", it)) }
        if (m.rotationDegrees != 0) add("Rotation" to "${m.rotationDegrees}°")
        m.bitrate?.let { add("Bitrate" to "${it / 1000} kbps") }
        m.audioSampleRate?.let { add("Sample rate" to "$it Hz") }
        m.audioChannels?.let { add("Channels" to it.toString()) }
        add("Size" to Formatting.bytes(m.sizeBytes))
        add("HDR" to if (m.isHdr) "Yes" else "No")
        add("Imported" to formatDateTime(item.importedAtMs))
        missingReason?.let { add("Status" to "Missing: $it") }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.displayName) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                rows.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(k, Modifier.weight(0.4f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, Modifier.weight(0.6f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                m.warnings.forEach {
                    Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
internal fun ImportReportDialog(report: ImportReport, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (report.failures.isEmpty() && report.duplicates.isEmpty()) "Import complete" else "Import finished with notes") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("Added: ${report.added.size}")
                if (report.duplicates.isNotEmpty()) {
                    Text("Skipped as duplicates: ${report.duplicates.size}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                    report.duplicates.forEach {
                        Text("• ${it.name} is already in this project as \"${it.existingName}\".", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (report.failures.isNotEmpty()) {
                    Text("Not imported: ${report.failures.size}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                    report.failures.forEach {
                        Text("• ${it.name}: ${it.reason}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
