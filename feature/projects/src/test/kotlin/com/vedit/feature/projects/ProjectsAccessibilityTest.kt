package com.vedit.feature.projects

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.RecoveryRepository
import com.vedit.core.data.db.VeditDatabase
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.project.BackupManager
import com.vedit.core.project.LoadResult
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.SessionMarkers
import com.vedit.core.project.VeditArchive
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.media.ProbeResult
import com.vedit.feature.media.MediaLibrary
import com.vedit.feature.media.PickVideosAndPhotos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import androidx.compose.ui.test.isRoot
import com.vedit.core.model.ProjectSettings
import com.vedit.core.ui.A11yAudit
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
 * UI-09: the accessibility audit ([A11yAudit]) over the projects screen at the GT 50 Pro's size, empty
 * and with projects (recent row, list, folder chips, a project's menu), at 100% and 200% font size.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class ProjectsAccessibilityTest {
    init {
        // Robolectric's native graphics threads look these up through JNI; load them first.
        listOf("Buffer", "ByteBuffer", "ShortBuffer", "CharBuffer", "IntBuffer", "LongBuffer", "FloatBuffer", "DoubleBuffer").forEach { Class.forName("java.nio.$it") }
    }

    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.filesDir, "projects-a11y-${UUID.randomUUID()}").apply { mkdirs() }
    private val store = ProjectStore(File(root, "app"))
    private val db = Room.inMemoryDatabaseBuilder(context, VeditDatabase::class.java).build()
    private val repo = ProjectRepository(store, BackupManager(store), VeditArchive(store), db.projectDao(), Dispatchers.IO)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })
    private val markers = SessionMarkers(File(root, "app"))
    private val manager = ProjectSessionManager(repo, settings, markers, appScope)
    private val library = MediaLibrary(context, repo, Dispatchers.IO, { _, _ -> }) { error("no media in this test") }
    private val problems = linkedSetOf<String>()

    private fun show() {
        val vm = ProjectsViewModel(context, repo, manager, settings, RecoveryRepository(markers, store, Dispatchers.IO), library)
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) = Unit
                }
            }) {
                VeditTheme { ProjectsScreen(onOpenProject = {}, viewModel = vm) }
            }
        }
        compose.waitForIdle()
    }

    @After fun tearDown() {
        try { offMain { manager.close() } } finally {
            appScope.cancel()
            db.close()
            root.deleteRecursively()
        }
    }

    private fun audit(where: String) {
        compose.waitForIdle()
        for (r in compose.onAllNodes(isRoot()).fetchSemanticsNodes()) A11yAudit.problems(r, compose.density).forEach { problems += "$where — $it" }
    }

    private fun run(scale: String) {
        show()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("No projects yet").fetchSemanticsNodes().isNotEmpty() }
        audit("empty $scale")
        // PRJ-22: the new-project sheet (shape, colour swatches, hex and RGB fields).
        compose.onAllNodesWithText("New project").onFirst().performClick()
        compose.waitForIdle()
        audit("new project sheet $scale")
        compose.onNodeWithContentDescription("Close new project").performClick()
        compose.waitForIdle()
        offMain {
            repo.create("Holiday in the mountains with a long name that needs more than one line", ProjectSettings.DEFAULT, null)
            repo.create("Short", ProjectSettings.DEFAULT, "Trips")
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Short").fetchSemanticsNodes().isNotEmpty() }
        audit("list $scale")
        compose.onNodeWithContentDescription("Options for Short").performScrollTo().performClick()
        audit("project menu $scale")
        assertEquals("accessibility problems:\n" + problems.joinToString("\n"), emptyList<String>(), problems.toList())
    }

    @Test fun projectsPassTheAudit() = run("100%")

    @Test @Config(fontScale = 2f)
    fun projectsPassTheAuditAtTheLargestFontSize() = run("200%")

    private fun <T> offMain(block: suspend () -> T): T {
        val job = appScope.async { block() }
        waitFor { job.isCompleted }
        return runBlocking { job.await() }
    }

    private fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        val looper = shadowOf(Looper.getMainLooper())
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "condition not met within $timeoutMs ms" }
            looper.idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
    }
}
