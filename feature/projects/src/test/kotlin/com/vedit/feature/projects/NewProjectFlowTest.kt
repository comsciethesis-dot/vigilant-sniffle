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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.vedit.core.model.AspectRatio
import com.vedit.core.model.CanvasColor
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
import com.vedit.core.model.timeline.ClipKind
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.UUID

/**
 * The new project (PRJ-01, MED-01, PRJ-22) on the real projects screen: New project shows the sheet (shape and canvas
 * colour); its Add videos and photos opens the system photo picker; cancelling creates nothing; Add creates the project
 * with the picks in order on the main track and opens the editor; Start with this colour makes a project with a colour clip. The picker is replaced by a recording registry, and the
 * prober by a description of each file, since Robolectric can't decode media.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class NewProjectFlowTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.filesDir, "projects-${UUID.randomUUID()}").apply { mkdirs() }
    private val store = ProjectStore(File(root, "app"))
    private val db = Room.inMemoryDatabaseBuilder(context, VeditDatabase::class.java).build()
    private val repo = ProjectRepository(store, BackupManager(store), VeditArchive(store), db.projectDao(), Dispatchers.IO)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })
    private val markers = SessionMarkers(File(root, "app"))
    private val manager = ProjectSessionManager(repo, settings, markers, appScope)
    private val probes = mutableMapOf<String, ProbeResult>()
    private val library = MediaLibrary(context, repo, Dispatchers.IO, { _, _ -> }) { uri -> probes.getValue(uri.toString()) }
    private val registry = RecordingRegistry()
    private val opened = mutableListOf<String>()
    private lateinit var vm: ProjectsViewModel

    @Before fun setUp() {
        vm = ProjectsViewModel(context, repo, manager, settings, RecoveryRepository(markers, store, Dispatchers.IO), library)
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner {
                override val activityResultRegistry: ActivityResultRegistry = registry
            }) {
                VeditTheme { ProjectsScreen(onOpenProject = { opened += it }, viewModel = vm) }
            }
        }
        compose.waitForIdle()
    }

    /**
     * Presses New project once the list has loaded. Pressing it while "Loading projects…" is shown races
     * the empty state appearing under the finger ("Failed to inject touch input" on CI).
     */
    private fun newProject() {
        compose.waitUntil(10_000) { compose.onAllNodesWithText("No projects yet").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("New project").onFirst().performClick()
    }

    @After fun tearDown() {
        try { offMain { manager.close() } } finally {
            appScope.cancel()
            db.close()
            root.deleteRecursively()
        }
    }

    /** New project shows the sheet (shape and colour, PRJ-22); its Add videos and photos opens the system photo picker. */
    @Test fun newProjectShowsTheSheetThenThePhotoPicker() {
        newProject()
        compose.waitForIdle()
        compose.onNodeWithTag(NEW_PROJECT_SHEET_TAG).assertExists()
        compose.onNodeWithText("Or start with a colour").assertExists()
        assertTrue("nothing launched before the sheet's choice", registry.launches.isEmpty())
        pickMedia()
        val launch = registry.launches.single()
        assertTrue("the system photo picker: ${launch.contract}", launch.contract is PickVideosAndPhotos)
        compose.onNodeWithTag(NEW_PROJECT_SHEET_TAG).assertDoesNotExist()
    }

    @Test fun closingTheSheetCreatesNothing() {
        newProject()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close new project").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(NEW_PROJECT_SHEET_TAG).assertDoesNotExist()
        assertTrue(registry.launches.isEmpty())
        assertEquals(0, offMain { repo.search("").first().size })
    }

    @Test fun cancellingThePickerCreatesNothing() {
        newProject()
        pickMedia()
        compose.runOnIdle { registry.dispatchResult(registry.launches.single().requestCode, emptyList<Uri>()) }
        compose.waitForIdle()
        assertEquals(0, offMain { repo.search("").first().size })
        assertTrue(opened.isEmpty())
    }

    /**
     * PRJ-22, PRJ-23: 9:16, a hex colour, Start with this colour: a 1080 × 1920 project opens with a 5 s colour clip of that
     * colour on its main track, on a black canvas.
     */
    @Test fun startingWithAColourMakesAPortraitProjectWithAColourClip() {
        newProject()
        compose.waitForIdle()
        compose.onNodeWithText("9:16 portrait").performScrollTo().performClick()
        compose.onNode(hasContentDescription("Colour clip hex colour") and hasSetTextAction()).performScrollTo().performTextReplacement("#FF5500")
        compose.waitForIdle()
        compose.onNodeWithText("Start with this colour").performScrollTo().performClick()
        waitFor { opened.isNotEmpty() }
        val m = (offMain { repo.load(opened.single()) } as LoadResult.Loaded).manifest
        assertEquals(1080, m.settings.resolution.width)
        assertEquals(1920, m.settings.resolution.height)
        assertEquals(false, m.settings.originalAspect)
        assertEquals("the canvas stays black", CanvasColor.BLACK, m.settings.backgroundColor)
        val main = m.timeline.tracksOf(TrackKind.VIDEO).last()
        val colour = main.clips.single()
        assertEquals(ClipKind.COLOR, colour.kind)
        assertEquals(CanvasColor.rgb(255, 85, 0), colour.color)
        assertEquals(0L, colour.startUs)
        assertEquals(5_000_000L, colour.endUs)
        assertEquals(1, m.timeline.clipCount)
        assertTrue(registry.launches.isEmpty())
        // The next new project starts from this choice.
        val s = offMain { settings.current() }
        assertEquals(CanvasColor.rgb(255, 85, 0), s.defaultBackground)
        assertEquals(AspectRatio.PORTRAIT_9_16, s.defaultAspect)
        assertEquals(false, s.defaultOriginal)
    }

    @Test fun addingCreatesTheProjectWithThePicksInOrderAndOpensTheEditor() {
        val second = describe("b-second.mp4", MediaType.VIDEO, 1080, 1920, 29.97, 5_000_000)
        val photo = describe("a-photo.jpg", MediaType.IMAGE, 3000, 4000, null, null)
        val first = describe("c-first.mp4", MediaType.VIDEO, 1080, 1920, 29.97, 4_000_000)
        newProject()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Colour clip Teal").performScrollTo().performClick()
        pickMedia()
        // The order the picker returns is the order on the timeline (not alphabetical).
        compose.runOnIdle { registry.dispatchResult(registry.launches.single().requestCode, listOf(first, second, photo)) }
        waitFor { opened.isNotEmpty() }
        val id = opened.single()
        val m = (offMain { repo.load(id) } as LoadResult.Loaded).manifest
        assertTrue("automatic name: ${m.name}", m.name.matches(Regex("Project \\d{4}-\\d{2}-\\d{2} \\d{2}\\.\\d{2}")))
        val byId = m.media.associateBy { it.id }
        val main = m.timeline.tracksOf(TrackKind.VIDEO).first().clips.sortedBy { it.startUs }
        assertEquals(listOf("c-first.mp4", "b-second.mp4", "a-photo.jpg"), main.map { byId.getValue(it.mediaId).displayName })
        assertEquals(0L, main.first().startUs)
        assertEquals(main[0].endUs, main[1].startUs)
        assertEquals(main[1].endUs, main[2].startUs)
        // Video sound stays linked on the audio track.
        val sounds = m.timeline.tracksOf(TrackKind.AUDIO).flatMap { it.clips }
        assertEquals(2, sounds.size)
        assertTrue(sounds.all { s -> main.any { it.linkId != null && it.linkId == s.linkId } })
        // Format from the first video: 1080 short side, 29.97 fps; aspect stays Original (portrait).
        assertEquals(1080, m.settings.resolution.width)
        assertEquals(1920, m.settings.resolution.height)
        assertTrue(m.settings.frameRate.isEquivalentTo(FrameRate(30000, 1001)))
        assertTrue(m.settings.originalAspect)
        // PRJ-23: with videos and photos the colour is not used: no colour clip, and the canvas stays black.
        assertEquals(CanvasColor.BLACK, m.settings.backgroundColor)
        assertTrue(m.timeline.allClips().none { it.second.kind == ClipKind.COLOR })
    }

    private fun pickMedia() {
        compose.onNodeWithText("Add videos and photos").performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun describe(name: String, type: MediaType, w: Int, h: Int, fps: Double?, durationUs: Long?): Uri {
        val file = File(root, name).apply { writeBytes(ByteArray(2048) { (it * 7 + name.length).toByte() }) }
        val uri = Uri.fromFile(file)
        probes[uri.toString()] = ProbeResult.Supported(
            name, type,
            MediaMetadata(
                container = file.extension.uppercase(), videoCodec = if (type == MediaType.VIDEO) "H.264" else null,
                audioCodec = if (type == MediaType.VIDEO) "AAC" else null, durationUs = durationUs, width = w, height = h,
                frameRate = fps, sizeBytes = 2048, audioSampleRate = if (type == MediaType.VIDEO) 48_000 else null,
                audioChannels = if (type == MediaType.VIDEO) 2 else null,
            ),
            Fingerprint(2048, durationUs, name.padEnd(64, '0'), name.padEnd(64, '1')),
        )
        return uri
    }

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

    /** Records each launch instead of starting the system picker; the test answers with [dispatchResult]. */
    private class RecordingRegistry : ActivityResultRegistry() {
        data class Launch(val requestCode: Int, val contract: ActivityResultContract<*, *>)
        val launches = mutableListOf<Launch>()
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            launches += Launch(requestCode, contract)
        }
    }
}
