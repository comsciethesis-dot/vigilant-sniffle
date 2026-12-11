package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.ExportFormat
import com.vedit.core.model.ExportRangeKind
import com.vedit.core.model.export.ExportOutcome
import com.vedit.core.model.export.ExportRecord
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.export.ExportHistoryStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Milestone 6 Part B on the real export sheet: what to make (EXP-13), which part (EXP-12), the codec (EXP-08) and
 * this project's export history (EXP-11).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorExportPartBTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
    }
    @After fun tearDown() = graph.close()

    private fun SemanticsNodeInteraction.shown(): SemanticsNodeInteraction {
        runCatching { performScrollTo() }
        return assertExists()
    }

    private fun openSheet(vm: EditorViewModel) {
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready }
        compose.waitForIdle()
        compose.onNodeWithText("Export").performClick()
        compose.waitForIdle()
        waitFor { vm.export.setup.value != null && vm.export.choices.value != null }
        compose.waitForIdle()
    }

    @Test fun soundAloneHidesThePictureChoicesAndSavesToMusic() {
        val vm = graph.viewModel(graph.sampleProject("Trip"))
        openSheet(vm)
        for (label in listOf("Make", "Part", "Codec", "Video (MP4)", "Sound only (M4A)", "Sound only (WAV)", "Whole timeline", "In to out", "Selected clips", "H.264", "HEVC (H.265)")) {
            compose.onNodeWithText(label).shown()
        }
        compose.onNodeWithText("Sound only (WAV)").shown().performClick()
        waitFor { vm.export.setup.value!!.options.format == ExportFormat.WAV }
        compose.waitForIdle()
        compose.capture("m6b-export-wav")
        compose.onNodeWithText("Resolution").assertDoesNotExist()
        compose.onNodeWithText("Codec").assertDoesNotExist()
        compose.onNodeWithText(".wav").shown()
        compose.onNodeWithText("Gallery (Music/VEDIT Studio)").shown()
        compose.onNodeWithText("WAV · 16-bit PCM, 48 kHz stereo (lossless)").shown()
        assertEquals("Trip.wav", ExportController.fileName("Trip.mp4", ExportFormat.WAV))
        assertEquals("Trip.m4a", ExportController.fileName("Trip", ExportFormat.M4A))
    }

    @Test fun aRangeWithoutMarksOrSelectionIsRefusedWithWhatToDo() {
        val vm = graph.viewModel(graph.sampleProject("Trip"))
        openSheet(vm)
        compose.onNodeWithText("Selected clips").shown().performClick()
        waitFor { vm.export.setup.value!!.options.range == ExportRangeKind.SELECTION }
        waitFor { (vm.export.check.value as? ExportCheck.Refused)?.reasons?.any { "No clip is selected" in it } == true }
        compose.waitForIdle()
        compose.onNodeWithText("No clip is selected", substring = true).shown()
    }

    @Test fun theProjectsPastExportsAreListedWithTheirResult() {
        val projectId = graph.sampleProject("Trip")
        val vm = graph.viewModel(projectId)
        ExportHistoryStore.add(
            context,
            ExportRecord("h1", projectId, "Trip", "Trip old.mp4", "1920×1080 · 30 fps · H.264 · 0:00.00 to 0:10.00 (10.0 s)", ExportOutcome.FAILED, 1_000, 500, message = "No room"),
        )
        openSheet(vm)
        compose.onNodeWithText(EXPORT_HISTORY).shown()
        compose.onNodeWithText("Trip old.mp4").shown()
        compose.onNodeWithText("Failed: No room").shown()
        compose.onNodeWithText("Remove from list").shown().performClick()
        waitFor { ExportHistoryStore.history.value.records.none { it.id == "h1" } }
        assertTrue(ExportHistoryStore.history.value.forProject(projectId).isEmpty())
    }
}
