package com.vedit.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.ui.ErrorBanner
import com.vedit.core.ui.ErrorState
import com.vedit.core.ui.LoadingState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Device capabilities (DEV-01) with export of the text report (DEV-02). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceCapabilitiesScreen(onBack: () -> Unit, viewModel: DeviceCapabilitiesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) viewModel.export(uri)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Device capabilities") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) { Icon(Icons.Outlined.Refresh, "Read again") }
                    if (state is CapabilitiesState.Ready) {
                        IconButton(onClick = {
                            saveLauncher.launch("vedit-device-report-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.txt")
                        }) { Icon(Icons.Outlined.Save, "Export report as a text file") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            message?.let { ErrorBanner(it, viewModel::dismissMessage, Modifier.padding(12.dp)) }
            when (val s = state) {
                CapabilitiesState.Loading -> LoadingState("Reading device capabilities…")
                is CapabilitiesState.Failed -> ErrorState(s.message, onRetry = { viewModel.refresh() })
                is CapabilitiesState.Ready -> SelectionContainer {
                    Text(
                        s.report,
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}
