package com.vedit.feature.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.transition.Transition
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.render.text.EffectTileSource
import com.vedit.engine.render.text.TileFrames
import com.vedit.engine.render.text.TransitionTileSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections

/**
 * M5 Part B at the GT 50 Pro's size: the Transition tool on a clip that another clip touches, the Transitions panel
 * (tabs, None, moving tiles), choosing and playing, length, easing, direction, sound crossfade, Apply to all, the
 * held-frame note, saved transitions, and saved effects in the Effects panel. Tiles come from stand-ins (no GPU).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorTransitionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private val played = ArrayList<Pair<Long, Long>>()
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

    private fun frames() = TileFrames((0 until 3).map { i -> Bitmap.createBitmap(18, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF000000.toInt() or (i * 0x404040)) } }, 30)

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        vm.transitions.tiles = object : TransitionTileSource {
            override suspend fun transitionFrames(typeId: String): TileFrames { asked += typeId; return frames() }
        }
        vm.effects.tiles = object : EffectTileSource {
            override suspend fun effectFrames(effectId: String, large: Boolean): TileFrames = frames()
        }
        vm.transitions.player = { from, until, onEnd -> played += from to until; onEnd() }
        vm.effects.player = { _, _, onEnd -> onEnd() }
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        // Move the photo (10 s) to touch the video's end (8 s), so the cut can take a transition.
        val photo = timeline.allClips().map { it.second }.first { it.kind == ClipKind.IMAGE }
        vm.edit { t, fm -> ClipEdits.move(t, fm, listOf(photo.id), photo.id, 8_000_000) }
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private val video: Clip get() = timeline.allClips().map { it.second }.first { it.kind == ClipKind.VIDEO }
    private val photo: Clip get() = timeline.allClips().map { it.second }.first { it.kind == ClipKind.IMAGE }
    private fun transition(): Transition? = timeline.trackOf(video.id)!!.transitions.singleOrNull()
    private fun undoSteps() = session.history.value.past.size
    private fun node(d: String) = compose.onNodeWithContentDescription(d)

    private fun tools(): List<String> = compose.onAllNodes(hasTestTag(TOOL_LABEL_TAG) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)), useUnmergedTree = true)
        .fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text } }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun tab(label: String) { compose.onNodeWithTag(transitionGroupTag(label)).performScrollTo().performClick(); compose.waitForIdle() }

    private fun tile(d: String) {
        if (compose.onAllNodesWithContentDescription(d).fetchSemanticsNodes().isEmpty()) {
            runCatching { node(TRANSITIONS_GRID).performScrollToNode(hasContentDescription(d)) }
            compose.waitForIdle()
        }
        node(d).performClick(); compose.waitForIdle()
    }

    private fun click(d: String) { node(d).performScrollTo().performClick(); compose.waitForIdle() }

    private fun openPanel() {
        vm.actions.select(video.id); compose.waitForIdle()
        tool(TRANSITION_TOOL)
        compose.onNodeWithTag(TRANSITIONS_PANEL_TAG).assertExists()
    }

    @Test fun theToolShowsOnlyWhereAClipTouchesTheEnd() {
        vm.actions.select(video.id); compose.waitForIdle()
        assertTrue(TRANSITION_TOOL in tools())
        vm.actions.select(photo.id); compose.waitForIdle()
        assertFalse("the last clip has no cut after it", TRANSITION_TOOL in tools())
    }

    @Test fun choosingATransitionPutsItAtTheCutAndPlaysIt() {
        openPanel()
        compose.capture("m5b-transitions-panel")
        assertTrue("moving tiles were asked for", asked.isNotEmpty())
        val before = undoSteps()
        tile("Transition Crossfade")
        val tr = transition()!!
        assertEquals("crossfade", tr.typeId)
        assertEquals(video.id, tr.fromClipId)
        assertEquals(photo.id, tr.toClipId)
        assertEquals(before + 1, undoSteps())
        val start = 8_000_000 - tr.durationUs / 2
        assertEquals(listOf(start - TransitionActions.LEAD_US to start + tr.durationUs + TransitionActions.LEAD_US), played)
        // The video's file ends at 8 s: its last frame holds, and the panel says so.
        compose.onNodeWithTag(TRANSITION_HELD_TAG).assertExists()
        compose.capture("m5b-transition-settings")
        // Easing, a direction, the sound crossfade.
        click("Easing Ease in")
        assertEquals(Easing.EASE_IN, transition()!!.easing)
        tab("Slide")
        tile("Transition Slide")
        assertEquals("slide", transition()!!.typeId)
        click("Direction Up")
        assertEquals(2.0, transition()!!.values["direction"]!!, 0.0)
        compose.onNode(hasClickAction() and hasText(TRANSITION_SOUND)).performScrollTo().performClick(); compose.waitForIdle()
        assertFalse(transition()!!.audioCrossfade)
        // None removes it; undo brings it back.
        tab("Basic")
        tile(TRANSITION_NONE)
        assertNull(transition())
        vm.undo(); compose.waitForIdle()
        assertEquals("slide", transition()!!.typeId)
        node(TRANSITIONS_DONE).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(TRANSITIONS_PANEL_TAG).assertDoesNotExist()
    }

    @Test fun aSavedTransitionCanBeUsedAgainAndDeleted() {
        openPanel()
        tab("Wipe")
        tile("Transition Circle")
        compose.onNode(hasClickAction() and hasText(TRANSITION_SAVE)).performScrollTo().performClick(); compose.waitForIdle()
        waitFor { vm.transitions.presets.presets.value.transitions.isNotEmpty() }
        assertEquals("Circle 1", vm.transitions.presets.presets.value.transitions.single().name)
        tab("Basic")
        tile(TRANSITION_NONE)
        assertNull(transition())
        tab(MY_TRANSITIONS)
        tile("Saved transition Circle 1")
        assertEquals("circle", transition()!!.typeId)
        click("Delete Circle 1")
        waitFor { vm.transitions.presets.presets.value.transitions.isEmpty() }
    }

    @Test fun aSavedEffectIsOfferedInMyEffects() {
        vm.setPlayhead(1_000_000); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        compose.onNodeWithContentDescription("Effect Blur").performClick(); compose.waitForIdle()
        node(EFFECTS_DONE).performClick(); compose.waitForIdle()
        tool("Adjust")
        compose.onNode(hasClickAction() and hasText(EFFECT_SAVE_PRESET)).performClick(); compose.waitForIdle()
        waitFor { vm.transitions.presets.presets.value.effects.isNotEmpty() }
        assertEquals("Blur 1", vm.transitions.presets.presets.value.effects.single().name)
        node(EFFECT_ADJUST_DONE).performClick(); compose.waitForIdle()
        vm.actions.clearSelection(); vm.setPlayhead(5_000_000); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        node(EFFECTS_MINE).performClick(); compose.waitForIdle()
        compose.capture("m5b-my-effects")
        node("Saved effect Blur 1").performClick(); compose.waitForIdle()
        val fx = timeline.allClips().map { it.second }.filter { it.isEffect }.toList()
        assertEquals(2, fx.size)
        assertTrue(fx.all { it.videoEffect!!.effectId == "blur" })
    }

    @Test fun aSplitOpensFromItsCutButtonAndSaysHowItsSidesDiffer() {
        val whole = video
        vm.edit { t, fm -> ClipEdits.split(t, fm, 4_000_000, listOf(whole.id)) }
        compose.waitForIdle()
        vm.actions.clearSelection(); compose.waitForIdle()
        // The timeline's button on the cut (what a tap there calls).
        vm.transitions.openAt(video.id); compose.waitForIdle()
        compose.onNodeWithTag(TRANSITIONS_PANEL_TAG).assertExists()
        tab("Wipe")
        tile("Transition Clock Wipe")
        assertEquals("clock_wipe", transition()!!.typeId)
        compose.onNodeWithTag(TRANSITION_HELD_TAG).assertExists()
        assertTrue(compose.onAllNodesWithText(TransitionActions.CONTINUOUS_NOTE).fetchSemanticsNodes().isNotEmpty())
    }
}
