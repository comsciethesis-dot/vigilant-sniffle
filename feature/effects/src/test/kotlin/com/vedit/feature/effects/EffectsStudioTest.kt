package com.vedit.feature.effects

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.EffectRequests
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.db.VeditDatabase
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.effect.EffectDocs
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.project.BackupManager
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.VeditArchive
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.media.ProbeResult
import com.vedit.engine.render.text.EffectTileSource
import com.vedit.engine.render.text.TileFrames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import androidx.compose.ui.test.isRoot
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
 * Effects Studio (UI-07, FX-03) at the GT 50 Pro's size (1208×2644 px): every effect by group with a large moving
 * tile, its description and settings; search; bookmarks shared with the editor; an effect's page with "Try on my
 * video" (a stand-in picker; nothing is imported) and "Add to project".
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EffectsStudioTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val root = File(context.filesDir, "studio-${UUID.randomUUID()}").apply { mkdirs() }
    private val store = ProjectStore(File(root, "app"))
    private val db = Room.inMemoryDatabaseBuilder(context, VeditDatabase::class.java).build()
    private val repo = ProjectRepository(store, BackupManager(store), VeditArchive(store), db.projectDao(), Dispatchers.IO)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })
    private val requests = EffectRequests()
    private lateinit var vm: EffectsStudioViewModel
    private var opened = 0
    private var picked: Uri? = null
    private var pickerCalls = 0

    private val tiles = object : EffectTileSource {
        override suspend fun effectFrames(effectId: String, large: Boolean): TileFrames {
            check(large) { "Effects Studio asks for the large tiles" }
            return TileFrames((0 until 3).map { i -> Bitmap.createBitmap(36, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF000000.toInt() or (i * 0x404040)) } }, 30)
        }
    }

    @Before fun setUp() {
        listOf("Buffer", "ByteBuffer", "ShortBuffer", "CharBuffer", "IntBuffer", "LongBuffer", "FloatBuffer", "DoubleBuffer").forEach { Class.forName("java.nio.$it") }
        vm = EffectsStudioViewModel(context, settings, requests, repo)
        vm.tiles = tiles
        compose.setContent {
            VeditTheme {
                EffectsStudioScreen(onOpenEditor = { opened++ }, viewModel = vm, picker = { onPicked -> { pickerCalls++; onPicked(picked) } })
            }
        }
        compose.waitForIdle()
    }

    @After fun tearDown() {
        scope.cancel()
        db.close()
        root.deleteRecursively()
    }

    private fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "condition not met within $timeoutMs ms" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
    }

    private fun <T> offMain(block: suspend () -> T): T {
        val job = scope.async { block() }
        waitFor { job.isCompleted }
        return runBlocking { job.await() }
    }

    private fun row(name: String) = run {
        val d = "Effect $name"
        if (compose.onAllNodesWithContentDescription(d).fetchSemanticsNodes().isEmpty()) {
            runCatching { compose.onNodeWithContentDescription(STUDIO_LIST).performScrollToNode(hasContentDescription(d)) }
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription(d)
    }

    private fun group(g: EffectGroup) { compose.onNodeWithTag(studioGroupTag(g)).performScrollTo().performClick(); compose.waitForIdle() }

    /** UI-09: the accessibility audit ([A11yAudit]) over every group, the search and an effect's page. */
    private fun auditStudio(scale: String) {
        val problems = linkedSetOf<String>()
        fun audit(where: String) {
            compose.waitForIdle()
            for (r in compose.onAllNodes(isRoot()).fetchSemanticsNodes()) A11yAudit.problems(r, compose.density).forEach { problems += "$where $scale — $it" }
        }
        for (g in EffectGroup.LIBRARY) { group(g); audit(g.name) }
        compose.onNodeWithContentDescription(STUDIO_SEARCH).performClick(); audit("search")
        compose.onNodeWithContentDescription(STUDIO_SEARCH).performClick(); compose.waitForIdle()
        group(EffectGroup.BASIC); row("Blur").performClick(); audit("Blur page")
        assertEquals("accessibility problems:\n" + problems.joinToString("\n"), emptyList<String>(), problems.toList())
    }

    @Test fun studioPassesTheAccessibilityAudit() = auditStudio("100%")

    @Test @Config(fontScale = 2f)
    fun studioPassesTheAccessibilityAuditAtTheLargestFontSize() = auditStudio("200%")

    @Test fun everyGroupListsItsEffectsWithLargeTilesDescriptionsAndSettings() {
        for (g in EffectGroup.LIBRARY) {
            group(g)
            for (d in EffectRegistry.inGroup(g)) {
                row(d.name).assertExists()
                compose.onNodeWithText(d.description).assertExists()
                // Some effects share a settings line (Split 4 and Split 9), so any match will do.
                assertTrue(d.id, compose.onAllNodesWithText(EffectDocs.settingsLine(d)).fetchSemanticsNodes().isNotEmpty())
            }
        }
        group(EffectGroup.BASIC)
        // The tile is larger than the editor panel's (four per row, about 90 dp).
        val first = row(EffectRegistry.ALL.first().name).fetchSemanticsNode().boundsInRoot
        assertTrue("row height ${first.height / compose.density.density} dp", first.height / compose.density.density >= 100f)
    }

    @Test fun searchAndBookmarksAreSharedWithTheEditor() {
        compose.onNodeWithContentDescription(STUDIO_SEARCH).performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription(STUDIO_SEARCH_FIELD).performTextReplacement("snow"); compose.waitForIdle()
        row("Snow").assertExists()
        compose.onNodeWithContentDescription(STUDIO_SEARCH).performClick(); compose.waitForIdle()
        row("Blur").performTouchInput { longClick() }; compose.waitForIdle()
        waitFor { offMain { settings.current() }.effectBookmarks == listOf("blur") }
        compose.onNodeWithContentDescription(STUDIO_BOOKMARKS).performClick(); compose.waitForIdle()
        assertEquals("bookmarked", row("Blur").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test fun anEffectsPageShowsItsSettingsAndAddToProjectHandsItToTheEditor() {
        group(EffectGroup.PARTY)
        val def = EffectRegistry.inGroup(EffectGroup.PARTY).first()
        row(def.name).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(STUDIO_DETAIL_TAG).assertExists()
        for (s in def.settings) compose.onNodeWithText("• ${EffectDocs.describe(s)}").assertExists()
        // No project yet: a clear message, and nothing is handed over.
        compose.onNodeWithText(ADD_TO_PROJECT_BUTTON).performScrollTo().performClick()
        waitFor { vm.message.value != null }
        assertTrue(vm.message.value!!.contains("no project"))
        assertNull(requests.pending.value)
        assertEquals(0, opened)
        offMain { repo.create("Studio test", ProjectSettings.DEFAULT, null) }
        compose.onNodeWithText(ADD_TO_PROJECT_BUTTON).performScrollTo().performClick()
        waitFor { opened == 1 }
        assertEquals(def.id, requests.pending.value)
    }

    @Test fun tryOnMyVideoReportsAFileThatIsNotAVideoAndPreviewsAVideoWithoutImportingIt() {
        row("Blur").performClick(); compose.waitForIdle()
        // Closing the picker without a video changes nothing.
        compose.onNodeWithText(TRY_ON_BUTTON).performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(1, pickerCalls)
        assertEquals(TryOnState.None, vm.tryOn.value)
        // A file that isn't a video: the real reason.
        val notVideo = File(root, "notes.txt").apply { writeText("not a video") }
        picked = Uri.fromFile(notVideo)
        vm.prober = { ProbeResult.Unsupported("notes.txt", "this file type isn't supported (text)") }
        compose.onNodeWithText(TRY_ON_BUTTON).performScrollTo().performClick()
        waitFor { vm.tryOn.value is TryOnState.Failed }
        compose.onNodeWithText("\"notes.txt\" can't be used: this file type isn't supported (text)").assertExists()
        // A video: the preview shows it with the effect; no project and no media are created.
        val meta = MediaMetadata(container = "MP4", videoCodec = "video/avc", durationUs = 4_000_000, width = 1080, height = 1920, sizeBytes = 10)
        vm.prober = { ProbeResult.Supported("clip.mp4", MediaType.VIDEO, meta, Fingerprint(10, 4_000_000, "a".repeat(64), "b".repeat(64))) }
        compose.onNodeWithText(TRY_ON_BUTTON).performScrollTo().performClick()
        waitFor { vm.tryOn.value is TryOnState.Ready }
        compose.waitForIdle()
        compose.onNodeWithContentDescription(TRY_ON_PREVIEW).assertExists()
        val snap = TryOn.snapshot((vm.tryOn.value as TryOnState.Ready).item, "blur").getOrThrow()
        assertEquals("canvas has the video's shape", 720 * 1920 / 1080, snap.project.canvas.height)
        assertEquals(4_000_000L, TryOn.durationUs(snap))
        assertTrue(snap.timeline.allClips().any { it.second.videoEffect?.effectId == "blur" })
        assertNull(offMain { repo.lastOpenedId() })
        compose.onNodeWithText(TRY_ON_CLOSE).performClick(); compose.waitForIdle()
        assertEquals(TryOnState.None, vm.tryOn.value)
    }
}
