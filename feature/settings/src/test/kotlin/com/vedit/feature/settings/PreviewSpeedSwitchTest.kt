package com.vedit.feature.settings

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.settings.AppSettings
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.ui.VeditTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.UUID

/** Settings › Show preview speed (FX-01) at the GT 50 Pro's size: off by default, a 56 dp switch, kept in the settings. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class PreviewSpeedSwitchTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.filesDir, "settings-${UUID.randomUUID()}").apply { mkdirs() }
    private val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })

    @After fun tearDown() { root.deleteRecursively() }

    @Test fun offByDefaultAndTheSwitchTurnsItOnAndOff() {
        assertFalse(AppSettings().showPreviewSpeed)
        compose.setContent {
            VeditTheme {
                val s by settings.settings.collectAsState(AppSettings())
                val scope = rememberCoroutineScope()
                PreviewSpeedSwitch(s.showPreviewSpeed) { on -> scope.launch { settings.setShowPreviewSpeed(on) } }
            }
        }
        val switch = compose.onNode(isToggleable() and hasText(SHOW_PREVIEW_SPEED, substring = true))
        assertEquals(ToggleableState.Off, switch.fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
        assertEquals(true, switch.fetchSemanticsNode().boundsInRoot.height / compose.density.density >= 55.5f)
        switch.performClick()
        waitFor { runBlocking { settings.current().showPreviewSpeed } }
        // The saved value reaches the screen through the settings flow, a moment after the write: wait for it.
        compose.waitUntil(10_000) { switch.fetchSemanticsNode().config[SemanticsProperties.ToggleableState] == ToggleableState.On }
        assertEquals(ToggleableState.On, switch.fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
        switch.performClick()
        waitFor { !runBlocking { settings.current().showPreviewSpeed } }
        compose.onNodeWithText(SHOW_PREVIEW_SPEED).assertExists()
    }

    private fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "condition not met within $timeoutMs ms" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
    }
}
