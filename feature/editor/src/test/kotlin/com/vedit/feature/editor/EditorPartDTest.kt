package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.ui.VeditTheme
import com.vedit.feature.media.RelinkUi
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
 * Milestone 2 Part D on the real editor screen: the offline-file notice with its relink action (MED-09,
 * MED-10), and the export sheet's choices (EXP-04, EXP-06, EXP-07, EXP-09).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorPartDTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
    }
    @After fun tearDown() = graph.close()

    /** Scrolls the sheet to the node when it is in a scrolling column; it is on screen otherwise. */
    private fun SemanticsNodeInteraction.shown(): SemanticsNodeInteraction {
        runCatching { performScrollTo() }
        return assertExists()
    }

    @Test fun anOfflineFileShowsAFriendlyMessageAndRelinksNeverARawError() {
        val vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        // The sample song "gone.mp3" (0–20 s, under the playhead) has no file.
        waitFor { vm.offline.value != null }
        compose.waitForIdle()
        compose.capture("partd-offline")
        val notice = vm.offline.value!!
        assertEquals("s1", notice.item.id)
        assertTrue(notice.atPlayhead)
        compose.onNodeWithText("This file was renamed, moved or deleted. Tap to relink.").assertExists()
        compose.onNodeWithText("\"gone.mp3\"", substring = true).assertExists()
        // The reason the owner sees is never the system's exception text.
        assertEquals(setOf("This file was renamed, moved or deleted. Tap to relink."), vm.missing.value.values.toSet())
        for (raw in listOf("ENOENT", "No such file", "Exception", "open failed", "FileNotFound")) {
            assertEquals("raw error \"$raw\" shown", 0, compose.onAllNodes(hasText(raw, substring = true)).fetchSemanticsNodes().size)
            assertTrue(vm.previewNotices.value.none { raw in it })
        }
        assertTrue("the offline file has its own notice, not a raw one", vm.previewNotices.value.none { "gone.mp3" in it })

        // Tapping it starts the relink flow for that file (the picker opens; its fingerprint check is MED-10's).
        compose.onNodeWithText("Relink").performClick()
        compose.waitForIdle()
        val state = vm.relink.state.value
        assertTrue("relink started: $state", state is RelinkUi.Picking && state.item.id == "s1")
        vm.relink.dismiss()

        // Readability is checked again when the editor comes back to the foreground.
        val missingFile = java.io.File(graph.root, "gone.mp3")
        missingFile.writeBytes(ByteArray(64))
        vm.onResume()
        waitFor { vm.missing.value.isEmpty() }
        waitFor { vm.offline.value == null }
        compose.waitForIdle()
        compose.onNodeWithText("This file was renamed, moved or deleted. Tap to relink.").assertDoesNotExist()
    }

    @Test fun theExportSheetShowsNameResolutionRateQualityEstimateAndLocation() {
        val vm = graph.viewModel(graph.sampleProject("Trip"))
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready }
        compose.waitForIdle()
        compose.onNodeWithText("Export").performClick()
        // Compose the sheet (its LaunchedEffect opens the controller) before waiting on the checks.
        compose.waitForIdle()
        waitFor { vm.export.setup.value != null && vm.export.choices.value != null }
        compose.waitForIdle()
        compose.capture("partd-export-sheet")
        val setup = vm.export.setup.value!!
        assertTrue("default name is the project name plus the date: ${setup.baseName}", setup.baseName.matches(Regex("Trip \\d{4}-\\d{2}-\\d{2} \\d{2}\\.\\d{2}")))
        for (label in listOf("File name", "Resolution", "Frame rate", "Quality", "Estimated size", "Save location")) {
            compose.onNodeWithText(label).shown().assertExists()
        }
        for (chip in listOf("720p", "1080p", "2K", "4K", "24", "25", "30", "50", "60", "Auto", "Smaller", "Standard", "High")) {
            compose.onNodeWithText(chip).shown().assertExists()
        }
        compose.onNodeWithText("Gallery (Movies/VEDIT Studio)").shown().assertExists()
        // The estimate follows the quality.
        waitFor { vm.export.check.value !is ExportCheck.Checking }
        compose.onNodeWithText("about ", substring = true).shown().assertExists()
        compose.onNodeWithText("High").shown().performClick()
        waitFor { vm.export.setup.value!!.options.quality == com.vedit.core.model.ExportQuality.HIGH }
    }
}
