package com.vedit.feature.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.color.CurveChannel
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * M5 Part C at the GT 50 Pro's size: Filters and Adjust in the main toolbar add an Adjust clip over everything below and open
 * the colour panel; a clip's Filters, Adjust and Chroma key work on its layer only and reuse its colour clip; tabs, filters,
 * rulers, the curve editor, Reset and the before/after button change what they should, each change one undo step.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorColorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun colourClips(id: String = ColorDefs.ADJUST_ID): List<Clip> = timeline.allClips().map { it.second }.filter { it.videoEffect?.effectId == id }.toList()
    private fun undoSteps() = session.history.value.past.size

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun tools(): List<String> = compose.onAllNodes(hasTestTag(TOOL_LABEL_TAG) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)), useUnmergedTree = true)
        .fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text } }

    private fun tag(t: String) { compose.onNodeWithTag(t).performScrollTo().performClick(); compose.waitForIdle() }

    @Test fun adjustInTheToolbarAddsAnAdjustmentClipAndOpensThePanel() {
        vm.setPlayhead(1_000_000); compose.waitForIdle()
        assertTrue(FILTERS_TOOL in tools() && ADJUST_TOOL in tools())
        tool(ADJUST_TOOL)
        val clip = colourClips().single()
        assertEquals(EffectTarget.ALL_BELOW, clip.videoEffect!!.target)
        assertEquals(setOf(clip.id), vm.view.value.selection)
        compose.onNodeWithTag(COLOR_PANEL_TAG).assertExists()
        assertEquals(ColorTab.ADJUST, vm.view.value.colorTab)
        // Typing an exact value is one undo step.
        val before = undoSteps()
        vm.effects.set(mapOf(ColorKeys.CONTRAST to 30.0)); compose.waitForIdle()
        assertEquals(30.0, colourClips().single().videoEffect!!.values[ColorKeys.CONTRAST]!!, 0.0)
        assertEquals(before + 1, undoSteps())
        // Reset puts the Adjust tab back; the check mark closes the panel.
        compose.onNodeWithTag(COLOR_PANEL_TAG).assertExists()
        compose.onNodeWithContentDescription(COLOR_DONE).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(COLOR_PANEL_TAG).assertDoesNotExist()
        assertTrue("an Adjust clip's tools", "Apply to" in tools() && "Adjust" in tools())
        tool("Adjust")
        compose.onNodeWithTag(COLOR_PANEL_TAG).assertExists()
        vm.color.resetTab(ColorTab.ADJUST); compose.waitForIdle()
        assertEquals(0.0, colourClips().single().videoEffect!!.values[ColorKeys.CONTRAST]!!, 0.0)
    }

    @Test fun filtersTabsAndCurvesChangeTheGrade() {
        tool(FILTERS_TOOL)
        assertEquals(ColorTab.FILTERS, vm.view.value.colorTab)
        tag(colorFilterTag(2))
        assertEquals(2.0, colourClips().single().videoEffect!!.values[ColorKeys.PRESET_KEY]!!, 0.0)
        tag(colorTabTag(ColorTab.CURVES))
        tag(colorChannelTag(CurveChannel.RED))
        val curve = compose.onNodeWithTag(COLOR_CURVE_TAG)
        val size = curve.fetchSemanticsNode().size
        // Drag the middle point of the red curve up.
        curve.performTouchInput {
            down(androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f))
            for (i in 1..10) moveTo(androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * (0.5f - 0.025f * i)))
            up()
        }
        compose.waitForIdle()
        val y = colourClips().single().videoEffect!!.values[ColorKeys.curveY(CurveChannel.RED, 2)]!!
        assertTrue("the red middle point moved up ($y)", y > 60)
        assertEquals(50.0, colourClips().single().videoEffect!!.values[ColorKeys.curveY(CurveChannel.MASTER, 2)]!!, 0.0)
    }

    @Test fun aClipsColourButtonsWorkOnItsLayerAndReuseItsClips() {
        val video = timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }
        vm.actions.select(video.id); compose.waitForIdle()
        assertTrue(listOf(FILTERS_TOOL, ADJUST_TOOL, CHROMA_TOOL).all { it in tools() })
        tool(ADJUST_TOOL)
        val adjust = colourClips().single()
        assertEquals(video.startUs to video.endUs, adjust.startUs to adjust.endUs)
        assertEquals(EffectTarget.MAIN_TRACK, adjust.videoEffect!!.target)
        compose.onNodeWithContentDescription(COLOR_DONE).performClick(); compose.waitForIdle()
        vm.actions.select(video.id); compose.waitForIdle()
        tool(ADJUST_TOOL)
        assertEquals("the same Adjust clip is reopened", listOf(adjust.id), colourClips().map { it.id })
        compose.onNodeWithContentDescription(COLOR_DONE).performClick(); compose.waitForIdle()
        vm.actions.select(video.id); compose.waitForIdle()
        tool(CHROMA_TOOL)
        val key = colourClips(ColorDefs.CHROMA_ID).single()
        compose.onNodeWithTag(EFFECT_ADJUST_TAG).assertExists()
        assertTrue("the key applies before the grade", timeline.tracks.indexOf(timeline.trackOf(key.id)) > timeline.tracks.indexOf(timeline.trackOf(adjust.id)))
    }

    @Test fun beforeAfterDrawsWithoutGradingOnlyWhileHeld() {
        tool(ADJUST_TOOL)
        assertFalse(vm.color.comparing.value)
        vm.color.compare(true); compose.waitForIdle()
        assertTrue(vm.color.comparing.value)
        vm.color.compare(false); compose.waitForIdle()
        assertFalse(vm.color.comparing.value)
        val inputs = PlaybackInputs(session.manifest.value, emptyMap(), emptyMap(), null, beforeGrading = true)
        assertTrue(inputs.render().timeline.allClips().none { it.second.videoEffect?.effectId == ColorDefs.ADJUST_ID })
        assertNotEquals(0, colourClips().size)
        assertTrue("the project itself keeps its grading", PlaybackInputs(session.manifest.value, emptyMap(), emptyMap()).render().timeline.allClips().any { it.second.videoEffect?.effectId == ColorDefs.ADJUST_ID })
    }
}
