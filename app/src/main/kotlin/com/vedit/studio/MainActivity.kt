package com.vedit.studio

import android.content.Intent
import android.net.Uri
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
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sessions: ProjectSessionManager
    @Inject lateinit var settingsRepository: SettingsRepository

    /** A file another app asked us to open (PRJ-21), until the owner has answered the import prompt. */
    private val incomingVedit = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) takeIncoming(intent)
        val app = application as VeditApplication
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val ready by app.startupDone.collectAsStateWithLifecycle()
            val incoming by incomingVedit.collectAsStateWithLifecycle()
            VeditTheme(trueBlack = settings.theme == ThemeMode.TRUE_BLACK) {
                if (ready) VeditNavHost(incoming, onIncomingHandled = { incomingVedit.value = null }) else LoadingState("Starting…")
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeIncoming(intent)
    }

    private fun takeIncoming(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let { incomingVedit.value = it }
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
