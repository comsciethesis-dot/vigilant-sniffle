package com.vedit.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vedit.core.model.Formatting
import com.vedit.core.model.export.ExportOutcome
import com.vedit.core.model.export.ExportRecord
import com.vedit.engine.export.ExportService
import com.vedit.engine.export.QueuedExport
import java.text.DateFormat
import java.util.Date

const val EXPORT_QUEUE = "Waiting to export"
const val EXPORT_HISTORY = "Export history"

/** The exports waiting behind the running one, in order, each with Remove (EXP-14). Nothing when the queue is empty. */
@Composable
internal fun ExportQueueList(queue: List<QueuedExport>, onRemove: (String) -> Unit) {
    if (queue.isEmpty()) return
    Text(EXPORT_QUEUE, style = MaterialTheme.typography.titleSmall)
    queue.forEachIndexed { i, q ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${i + 1}. ${q.displayName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${q.projectName} · ${q.summary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { onRemove(q.id) }, Modifier.heightIn(min = 48.dp)) { Text("Remove") }
        }
    }
}

/** This project's past exports, newest first (EXP-11): what was made, when, how it ended, with Open and Share. */
@Composable
internal fun ExportHistoryList(records: List<ExportRecord>, onOpen: (ExportRecord) -> Unit, onShare: (ExportRecord) -> Unit, onForget: (ExportRecord) -> Unit) {
    if (records.isEmpty()) return
    Text(EXPORT_HISTORY, style = MaterialTheme.typography.titleSmall)
    val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    records.take(SHOWN).forEach { r ->
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(r.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val result = when (r.outcome) {
                ExportOutcome.DONE -> "${Formatting.bytes(r.bytes)} in ${ExportService.formatRemaining(r.elapsedMs)}"
                ExportOutcome.FAILED -> "Failed: ${r.message ?: "no reason was given"}"
                ExportOutcome.CANCELLED -> "Cancelled"
            }
            Text("${format.format(Date(r.finishedAtMs))} · ${r.summary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(result, style = MaterialTheme.typography.bodySmall, color = if (r.outcome == ExportOutcome.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                if (r.outcome == ExportOutcome.DONE && r.uri != null) {
                    TextButton(onClick = { onOpen(r) }, Modifier.heightIn(min = 48.dp)) { Text("Open") }
                    TextButton(onClick = { onShare(r) }, Modifier.heightIn(min = 48.dp)) { Text("Share") }
                }
                TextButton(onClick = { onForget(r) }, Modifier.heightIn(min = 48.dp)) { Text("Remove from list") }
            }
        }
    }
    if (records.size > SHOWN) Text("And ${records.size - SHOWN} older.", style = MaterialTheme.typography.bodySmall)
}

private const val SHOWN = 10
