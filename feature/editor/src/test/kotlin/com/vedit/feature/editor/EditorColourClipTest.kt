package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.CanvasColor
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.ui.VeditTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PRJ-23 in the editor: the main bar's Colour clip adds a colour clip that is selected like any clip, with Colour (its
 * swatches), Duration, Split and Delete, and without tools that would do nothing to an even colour.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorColourClipTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private fun label(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }

    private fun tools(): List<String> =
        compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes().mapNotNull(::label)
            .map { it.removeSuffix(" On").removeSuffix(" Off") }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun colourClips() = session.manifest.value.timeline.allClips().map { it.second }.filter { it.kind == ClipKind.COLOR }.toList()

    @Test fun aColourClipIsAddedSelectedAndRecoloured() {
        val before = session.manifest.value.timeline.clipCount
        tool(COLOUR_CLIP_TOOL)
        waitFor { colourClips().isNotEmpty() }
        compose.waitForIdle()
        val clip = colourClips().single()
        assertEquals(before + 1, session.manifest.value.timeline.clipCount)
        assertEquals(5_000_000L, clip.durationUs)
        assertEquals(setOf(clip.id), vm.view.value.selection)
        val bar = tools()
        for (t in listOf(COLOUR_TOOL, "Transform", "Opacity", "Duration", "Split", "Delete")) assertTrue("$t in $bar", t in bar)
        for (t in listOf("Flip", "Canvas", FILTERS_TOOL, ADJUST_TOOL, CHROMA_TOOL, "Speed")) assertFalse("$t not in $bar", t in bar)

        tool(COLOUR_TOOL)
        val teal = CanvasColor.SWATCHES.first { it.name == "Teal" }.argb
        compose.onNode(hasContentDescription("Colour Teal") and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).performScrollTo().performClick()
        compose.waitForIdle()
        waitFor { colourClips().single().color == teal }
        waitFor { runBlocking { vm.settingsRepository.current().defaultBackground } == teal }
    }
}
