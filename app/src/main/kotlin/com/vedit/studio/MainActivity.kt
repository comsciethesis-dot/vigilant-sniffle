package com.vedit.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.data.settings.ThemeMode
import com.vedit.core.ui.LoadingState
import com.vedit.core.ui.VeditTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sessions: ProjectSessionManager
    @Inject lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as VeditApplication
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val ready by app.startupDone.collectAsStateWithLifecycle()
            VeditTheme(trueBlack = settings.theme == ThemeMode.TRUE_BLACK) {
                if (ready) VeditNavHost() else LoadingState("Starting…")
            }
        }
    }

    override fun onStart() {
        super.onStart()
        sessions.onAppStarted()
    }

    /** Autosave on `onStop` (PRJ-04). */
    override fun onStop() {
        sessions.onAppStopped()
        super.onStop()
    }
}
