package com.vedit.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.Formatting
import com.vedit.core.model.audio.LoudnessTarget
import com.vedit.core.model.audio.MasterSound
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.export.ExportDestination
import com.vedit.engine.export.GallerySave
import com.vedit.engine.export.plan.ExportChoices
import com.vedit.engine.export.plan.ExportPlanner

/** The export choices (EXP-04, EXP-06, EXP-07, EXP-09, EXP-10): name, size, rate, quality, estimate, location. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExportSetupForm(
    manifest: ProjectManifest,
    setup: ExportSetup,
    choices: ExportChoices?,
    check: ExportCheck,
    otherRunning: Boolean,
    ctl: ExportController,
    onLoudness: (LoudnessTarget) -> Unit,
    onChange: () -> Unit,
    onExport: () -> Unit,
) {
    val settings = manifest.settings
    val options = setup.options
    val destination = setup.destination

    Label("File name")
    if (destination is ExportDestination.Document) {
        Text(setup.documentLabel ?: "Chosen file", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else {
        OutlinedTextField(
            value = setup.baseName, onValueChange = { ctl.setBaseName(it.take(120)) }, singleLine = true,
            suffix = { Text(".mp4") }, isError = setup.baseName.isBlank(), modifier = Modifier.fillMaxWidth(),
        )
    }

    Label("Resolution")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val list = choices?.resolutions ?: emptyList()
        list.forEach { c ->
            FilterChip(
                selected = options.resolution == c.value, enabled = c.disabledReason == null,
                onClick = { ctl.setOptions(options.copy(resolution = c.value)) }, label = { Text(c.value.label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    val size = ExportPlanner.outputSize(settings, options.resolution)
    Note("${size.width}×${size.height}" + if (size == settings.resolution) " (the project's size)" else "")
    ExportPlanner.detailNote(options.resolution, manifest.timeline, manifest.media.associateBy { it.id })?.let {
        Text(it, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium)
    }
    unavailable(choices?.resolutions) { it.label }.forEach { Note(it) }

    Label("Frame rate")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val list = choices?.frameRates ?: emptyList()
        list.forEach { c ->
            FilterChip(
                selected = options.frameRate.isEquivalentTo(c.value), enabled = c.disabledReason == null,
                onClick = { ctl.setOptions(options.copy(frameRate = c.value)) }, label = { Text(c.value.label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    Note(
        if (options.frameRate.isEquivalentTo(settings.frameRate)) "${options.frameRate.label} fps, the project's rate, constant"
        else "${options.frameRate.label} fps, constant. The project is ${settings.frameRate.label} fps; each frame shows the nearest project frame.",
    )
    unavailable(choices?.frameRates) { "${it.label} fps" }.forEach { Note(it) }

    Label("Quality")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExportQuality.entries.forEach { q ->
            FilterChip(
                selected = options.quality == q, onClick = { ctl.setOptions(options.copy(quality = q)) }, label = { Text(q.label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    val plan = (check as? ExportCheck.Ready)?.plan ?: (check as? ExportCheck.Refused)?.plan
    plan?.let { Note(it.bitrateNote) }

    Label(EXPORT_LOUDNESS)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LoudnessTarget.entries.forEach { target ->
            FilterChip(
                selected = manifest.master.loudness == target, onClick = { onLoudness(target) }, label = { Text(target.label) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    Note(loudnessNote(manifest.master))

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Estimated size", Modifier.weight(0.4f), style = MaterialTheme.typography.labelLarge)
        Text(
            plan?.let { "about ${Formatting.bytes(it.estimatedBytes)}" } ?: if (check is ExportCheck.Checking) "Working it out…" else "—",
            Modifier.weight(0.6f), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Note("MP4 · H.264 video · AAC 48 kHz stereo")

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Save location", style = MaterialTheme.typography.labelLarge)
            Text(
                when (destination) {
                    is ExportDestination.Gallery -> "Gallery (${GallerySave.RELATIVE_PATH})"
                    is ExportDestination.Document -> setup.documentLabel ?: "Chosen file"
                    null -> "Not chosen yet"
                },
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onChange, Modifier.heightIn(min = 48.dp)) { Text(if (destination == null) "Choose" else "Change") }
    }
    if (destination !is ExportDestination.Gallery) {
        OutlinedButton(onClick = ctl::useGallery, Modifier.heightIn(min = 48.dp)) { Text("Save to Gallery instead") }
    }

    when (check) {
        ExportCheck.Checking -> Note("Checking the project, the encoder and free space…")
        is ExportCheck.Refused -> check.reasons.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        is ExportCheck.Ready -> Note("Encoder: ${check.encoderName} (${if (check.hardware) "hardware" else "software"}) · ${Formatting.bytes(check.freeBytes)} free")
    }
    if (otherRunning) Text("Another project is exporting. Wait for it to finish.", color = MaterialTheme.colorScheme.error)
    val nameOk = destination is ExportDestination.Document || setup.baseName.isNotBlank()
    Button(onClick = onExport, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = check is ExportCheck.Ready && destination != null && nameOk && !otherRunning) {
        Text("Export")
    }
}

/** One line per reason: "720p, 1080p unavailable: …", so a shared reason is said once. */
private fun <T> unavailable(list: List<ExportChoices.Choice<T>>?, label: (T) -> String): List<String> =
    list.orEmpty().filter { it.disabledReason != null }.groupBy { it.disabledReason!! }
        .map { (reason, items) -> "${items.joinToString(", ") { label(it.value) }} unavailable: $reason" }

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge)

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

const val EXPORT_LOUDNESS = "Loudness"

/** What the Loudness choice does, and the last measurement when there is one (AUD-10). */
internal fun loudnessNote(master: MasterSound): String {
    val target = master.loudness.lufs ?: return "Off: the mix as you hear it in the preview, peaks kept at −1 dBFS."
    val measured = master.measuredLufs
    val how = "The whole mix is measured first, then one gain brings it to ${"%.0f".format(target)} LUFS (ITU-R BS.1770); peaks stay at or below −1 dBFS."
    return if (measured == null) "$how Measured when you export; the preview then plays at the same level."
    else "$how Last measured ${"%.1f".format(measured)} LUFS, so ${"%+.1f".format(master.gainDb)} dB, also in the preview. Measured again at every export."
}
