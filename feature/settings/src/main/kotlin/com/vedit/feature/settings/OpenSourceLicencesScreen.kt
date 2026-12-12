package com.vedit.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vedit.core.ui.ErrorState
import com.vedit.core.ui.LoadingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface LicencesState {
    data object Loading : LicencesState
    data class Ready(val groups: List<LicenceGroup>, val fonts: List<FontLicence>) : LicencesState
    data class Failed(val message: String) : LicencesState
}

/** Settings › About › Open-source licences (QA-07): every library and font in the app, with the full licence texts. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenSourceLicencesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val state by produceState<LicencesState>(LicencesState.Loading) {
        value = withContext(Dispatchers.IO) {
            runCatching { LicenceCatalog.load(assets) }
                .fold({ LicencesState.Ready(it.first, it.second) }, { LicencesState.Failed("Couldn't read the licence list: ${it.message}") })
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Open-source licences") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        when (val s = state) {
            LicencesState.Loading -> LoadingState("Reading licences…")
            is LicencesState.Failed -> ErrorState(s.message, onRetry = null)
            is LicencesState.Ready -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item { Explain("VEDIT Studio is built with these open-source libraries and fonts. Each is used under the licence shown.") }
                items(s.groups, key = { it.licence }) { g ->
                    LicenceSection(g.title, g.libraries.map { lib -> lib.name + (lib.notice?.let { "\n$it" } ?: "") }, g.text)
                }
                if (s.fonts.isNotEmpty()) item { Explain("Fonts, each under the SIL Open Font License 1.1:") }
                items(s.fonts, key = { "font:" + it.font }) { f -> LicenceSection(f.font, emptyList(), f.text) }
            }
        }
    }
}

@Composable
private fun Explain(text: String) {
    Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LicenceSection(title: String, lines: List<String>, text: String) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        for (l in lines) Text("• $l", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { open = !open }) { Text(if (open) "Hide licence text" else "Show licence text") }
        if (open) Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
    HorizontalDivider()
}
