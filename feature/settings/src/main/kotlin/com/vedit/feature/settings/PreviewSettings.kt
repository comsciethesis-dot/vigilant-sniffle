package com.vedit.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.model.Formatting
import com.vedit.core.model.perf.PreviewResolution
import com.vedit.core.model.proxy.ProxyMode
import com.vedit.core.model.proxy.ProxyQuality

const val HARDWARE_ACCELERATION = "Hardware acceleration"

/**
 * Settings › Preview (SET-05): preview resolution (PRV-07), proxies and their size (PRV-08), hardware acceleration,
 * and the space proxy files use, with a way to delete them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreviewPerformanceSettings(s: AppSettings, proxyBytes: Long?, viewModel: SettingsViewModel, onDeleteProxies: () -> Unit) {
    Choices("Preview resolution") {
        PreviewResolution.entries.forEach { r -> FilterChip(s.previewResolution == r, { viewModel.setPreviewResolution(r) }, { Text(r.label) }) }
    }
    Hint(
        when (s.previewResolution) {
            PreviewResolution.AUTO -> "Full size; while playing, frames are composed smaller only when the preview can't keep up, and full size again once it can."
            else -> "The preview composes frames at ${s.previewResolution.label.lowercase()} size. Exports are always full size."
        },
    )
    Choices("Proxies") {
        ProxyMode.entries.forEach { m -> FilterChip(s.proxyMode == m, { viewModel.setProxyMode(m) }, { Text(m.label) }) }
    }
    Choices("Proxy size") {
        ProxyQuality.entries.forEach { q -> FilterChip(s.proxyQuality == q, { viewModel.setProxyQuality(q) }, { Text(q.label) }) }
    }
    Hint(
        when (s.proxyMode) {
            ProxyMode.AUTOMATIC -> "Videos too heavy to play several at once (for example 4K 60 fps) get a smaller copy for the preview, made in the background. Exports always use your original videos."
            ProxyMode.MANUAL -> "Proxies are made only when you choose Make proxies in the editor's project menu. Exports always use your original videos."
            ProxyMode.OFF -> "The preview always decodes your original videos."
        },
    )
    Hint("Proxy files use ${proxyBytes?.let { Formatting.bytes(it) } ?: "…"} on this phone.")
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedButton(onClick = onDeleteProxies, enabled = (proxyBytes ?: 0L) > 0L) { Text("Delete proxy files") }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(s.hardwareAcceleration, role = Role.Switch, onValueChange = viewModel::setHardwareAcceleration).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(HARDWARE_ACCELERATION, style = MaterialTheme.typography.bodyLarge)
            Text(
                "Uses the phone's video hardware to decode and encode. Off uses software codecs only: slower, and large sizes (such as 1080p export on some phones) may be refused with the reason.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = s.hardwareAcceleration, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
