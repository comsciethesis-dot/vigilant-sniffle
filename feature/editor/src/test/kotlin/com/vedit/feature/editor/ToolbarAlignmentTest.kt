package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.ui.VeditTheme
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
 * M3 Part B2, the bottom toolbar at 85%, 100% and 130% font size on the GT 50 Pro's screen: every icon on
 * one level line (labels hang below on one or two lines and never move them), no label ellipsized or cut,
 * and every button at least 48 dp in both directions. Checked at the main level, a group with switches,
 * the clip tools with the back arrow, and the Layer sub-level.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class ToolbarAlignmentTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    @Test @Config(fontScale = 0.85f) fun at85Percent() = checkEveryLevel(0.85f)

    @Test @Config(fontScale = 1.0f) fun at100Percent() = checkEveryLevel(1.0f)

    @Test @Config(fontScale = 1.3f) fun at130Percent() = checkEveryLevel(1.3f)

    private fun checkEveryLevel(scale: Float) {
        assertEquals(scale, context.resources.configuration.fontScale, 0.001f)
        val checked = mutableSetOf<String>()
        check("main", checked)
        tool("Edit options"); check("Edit options", checked); back()
        val video = (vm.load.value as EditorLoad.Ready).session.manifest.value.timeline.allClips().map { it.second }.first { it.kind == ClipKind.VIDEO }
        vm.actions.select(video.id); compose.waitForIdle()
        check("video clip", checked)
        tool("Layer"); check("Layer", checked); back()
        assertTrue("checked: $checked", checked.containsAll(listOf("Add media", "Snapping", "Bring forward", "Send backward")))
    }

    private fun check(where: String, checked: MutableSet<String>) {
        compose.waitForIdle()
        assertToolLabelsFit(compose, where, checked)
        val density = compose.density.density
        // The icons on screen (the bar scrolls sideways; icons past its edges have empty clipped bounds).
        val icons = compose.onAllNodes(hasTestTag(TOOL_ICON_TAG), useUnmergedTree = true).fetchSemanticsNodes().filter { it.boundsInRoot.height > 0f }
        assertTrue("$where: icons found", icons.size >= 2)
        val centres = icons.map { it.boundsInRoot.center.y }
        val spread = centres.max() - centres.min()
        assertTrue("$where: icon centres differ by $spread px: $centres", spread <= 0.5f)
        for (b in compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes()) {
            val w = b.size.width / density
            val h = b.size.height / density
            assertTrue("$where: a button is $w × $h dp", w >= 48f - 0.5f && h >= 48f - 0.5f)
        }
    }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun back() { compose.onNodeWithContentDescription(TOOLBAR_BACK).performClick(); compose.waitForIdle() }
}
