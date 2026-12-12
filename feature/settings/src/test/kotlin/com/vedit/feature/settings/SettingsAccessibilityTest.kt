package com.vedit.feature.settings

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.AppInfo
import com.vedit.core.data.BackupMirror
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.StorageRepository
import com.vedit.core.data.db.VeditDatabase
import com.vedit.core.data.log.FileLogSink
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.project.BackupManager
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.SessionMarkers
import com.vedit.core.project.VeditArchive
import com.vedit.core.ui.A11yAudit
import com.vedit.core.ui.VeditTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.UUID

/**
 * UI-09: the accessibility audit ([A11yAudit]) over the whole Settings screen and the Device
 * capabilities screen at the GT 50 Pro's size, at 100% and at 200% font size.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class SettingsAccessibilityTest {
    init {
        // Robolectric's native graphics threads look these up through JNI; load them first.
        listOf("Buffer", "ByteBuffer", "ShortBuffer", "CharBuffer", "IntBuffer", "LongBuffer", "FloatBuffer", "DoubleBuffer").forEach { Class.forName("java.nio.$it") }
    }

    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.filesDir, "settings-a11y-${UUID.randomUUID()}").apply { mkdirs() }
    private val store = ProjectStore(File(root, "app"))
    private val db = Room.inMemoryDatabaseBuilder(context, VeditDatabase::class.java).build()
    private val archive = VeditArchive(store)
    private val repo = ProjectRepository(store, BackupManager(store), archive, db.projectDao(), Dispatchers.IO)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })
    private val logs = FileLogSink(File(root, "logs"))
    private val appInfo = AppInfo("test", 1, "debug")

    @After fun tearDown() {
        scope.cancel()
        db.close()
        root.deleteRecursively()
    }

    private fun settingsScreen() {
        val vm = SettingsViewModel(
            context, settings, StorageRepository(context, store, logs, Dispatchers.IO), repo,
            ProjectSessionManager(repo, settings, SessionMarkers(File(root, "app")), scope),
            BackupMirror(context, store, archive, settings, scope, Dispatchers.IO), logs, appInfo,
        )
        compose.setContent { VeditTheme { SettingsScreen(onOpenDeviceCapabilities = {}, onOpenLicences = {}, viewModel = vm) } }
        waitFor { vm.usage.value != null }
        compose.waitForIdle()
        compose.onNodeWithText("Settings").assertExists()
    }

    private fun capabilitiesScreen() {
        val vm = DeviceCapabilitiesViewModel(context, appInfo)
        compose.setContent { VeditTheme { DeviceCapabilitiesScreen(onBack = {}, viewModel = vm) } }
        waitFor { vm.state.value !is CapabilitiesState.Loading }
        compose.waitForIdle()
    }

    private fun problems(where: String): List<String> {
        compose.waitForIdle()
        return compose.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { r -> A11yAudit.problems(r, compose.density).map { "$where — $it" } }
    }

    private fun assertNone(problems: List<String>) = assertEquals("accessibility problems:\n" + problems.joinToString("\n"), emptyList<String>(), problems)

    @Test fun settingsPassesTheAudit() { settingsScreen(); assertNone(problems("Settings")) }

    @Test @Config(fontScale = 2f)
    fun settingsPassesTheAuditAtTheLargestFontSize() { settingsScreen(); assertNone(problems("Settings 200%")) }

    @Test fun deviceCapabilitiesPassesTheAudit() { capabilitiesScreen(); assertNone(problems("Device capabilities")) }

    @Test @Config(fontScale = 2f)
    fun deviceCapabilitiesPassesTheAuditAtTheLargestFontSize() { capabilitiesScreen(); assertNone(problems("Device capabilities 200%")) }

    private fun licencesScreen() {
        compose.setContent { VeditTheme { OpenSourceLicencesScreen(onBack = {}) } }
        // The list is read on the IO dispatcher and handed back through the main looper, so idle that looper while waiting.
        waitFor(30_000) { compose.onAllNodesWithText("Apache License 2.0").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun licencesListEveryLicenceAndShowTheText() {
        licencesScreen()
        assertNone(problems("Licences"))
        compose.onAllNodesWithText("Show licence text")[0].performClick()
        compose.onNodeWithText("TERMS AND CONDITIONS", substring = true).assertExists()
        assertNone(problems("Licences, text open"))
    }

    @Test @Config(fontScale = 2f)
    fun licencesPassTheAuditAtTheLargestFontSize() { licencesScreen(); assertNone(problems("Licences 200%")) }

    private fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "condition not met within $timeoutMs ms" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
    }
}
