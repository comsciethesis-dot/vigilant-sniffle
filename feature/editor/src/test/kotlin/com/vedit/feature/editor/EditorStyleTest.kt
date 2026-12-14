package com.vedit.feature.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.render.text.EffectTileSource
import com.vedit.engine.render.text.TileFrames
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * FX-14 at the GT 50 Pro's size: a selected video clip's Style tool opens the Style panel (Video effects tab, None and
 * the twenty tiles); a tile puts the effect on the clip's layer for exactly the clip's time, another tile replaces it,
 * the strength slider changes it (one undo step), None takes it off, and reopening Style finds the clip's effect.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorStyleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession

    private val tiles = object : EffectTileSource {
        override suspend fun effectFrames(effectId: String, large: Boolean): TileFrames =
            TileFrames((0 until 2).map { Bitmap.createBitmap(18, 12, Bitmap.Config.ARGB_8888) }, 30)
    }

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        vm.effects.tiles = tiles
        vm.effects.player = { _, until, onEnd -> vm.setPlayhead(until); onEnd() }
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun effectClips(): List<Clip> = timeline.allClips().map { it.second }.filter { it.isEffect }.toList()
    private fun undoSteps() = session.history.value.past.size
    private fun node(d: String) = compose.onNodeWithContentDescription(d)

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun tile(name: String): SemanticsNodeInteraction {
        // Always scrolled into view: a tile still composed but scrolled off would take the tap meant for another.
        val d = "Effect $name"
        node(STYLE_GRID).performScrollToNode(hasContentDescription(d))
        compose.waitForIdle()
        return node(d)
    }

    private fun video(): Clip = timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }

    @Test fun styleShowsVideoEffectsAndATilePutsTheEffectOnTheClip() {
        val video = video()
        vm.actions.select(video.id); compose.waitForIdle()
        tool(STYLE_TOOL)
        compose.onNodeWithTag(STYLE_PANEL_TAG).assertExists()
        compose.onNodeWithTag(styleTabTag(ClipStyleTab.VIDEO)).assertExists()
        compose.capture("fx14-style-panel")
        node(STYLE_NONE).assertExists()
        val style = EffectRegistry.inGroup(EffectGroup.STYLE)
        assertEquals(20, style.size)
        for (d in style) tile(d.name).assertExists()
        // A tile: one effect clip over exactly the clip, on its layer only, selected; one undo step.
        val steps = undoSteps()
        tile("Comic").performClick(); compose.waitForIdle()
        val fx = effectClips().single()
        assertEquals("comic", fx.videoEffect!!.effectId)
        assertEquals(video.startUs, fx.startUs)
        assertEquals(video.endUs, fx.endUs)
        assertEquals(EffectTarget.MAIN_TRACK, fx.videoEffect!!.target)
        assertEquals(setOf(fx.id), vm.view.value.selection)
        assertEquals(steps + 1, undoSteps())
        compose.onNodeWithTag(STYLE_PANEL_TAG).assertExists()
        // Another tile replaces it; no second effect clip.
        tile("Noir").performClick(); compose.waitForIdle()
        assertEquals(listOf("noir"), effectClips().map { it.videoEffect!!.effectId })
        // The strength slider: one undo step when the finger lifts.
        val before = undoSteps()
        node("Strength").performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }
        compose.waitForIdle()
        waitFor { effectClips().single().videoEffect!!.values["strength"] == 40.0 }
        assertEquals(before + 1, undoSteps())
        compose.capture("fx14-style-slider")
        // Close, select the video again and reopen: its Style effect is found and chosen.
        node(STYLE_DONE).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(STYLE_PANEL_TAG).assertDoesNotExist()
        vm.actions.select(video.id); compose.waitForIdle()
        tool(STYLE_TOOL)
        assertEquals(setOf(effectClips().single().id), vm.view.value.selection)
        val chosen = tile("Noir").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        assertTrue("Noir is shown chosen: $chosen", chosen?.contains("selected") == true)
        // None takes it off and selects the video again.
        node(STYLE_NONE).performClick(); compose.waitForIdle()
        assertTrue(effectClips().isEmpty())
        assertEquals(setOf(video.id), vm.view.value.selection)
        assertNull(vm.style.selectedStyle())
    }

    @Test fun styleIsOnlyOfferedForVideoAndPhotoClips() {
        val audio = timeline.allClips().map { it.second }.firstOrNull { it.kind == ClipKind.AUDIO }
        if (audio != null) {
            vm.actions.select(audio.id); compose.waitForIdle()
            compose.onNode(hasText(STYLE_TOOL) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).assertDoesNotExist()
        }
        vm.actions.select(video().id); compose.waitForIdle()
        compose.onNode(hasText(STYLE_TOOL) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).assertExists()
    }

    /** FX-15, FX-16: the Body effects tab is there for a moving video, not for a photo; without a model it says which. */
    @Test fun bodyEffectsTabIsOnVideoClipsAndNeedsTheSegmentationModel() {
        val video = video()
        vm.actions.select(video.id); compose.waitForIdle()
        tool(STYLE_TOOL)
        compose.onNodeWithTag(styleTabTag(ClipStyleTab.BODY)).assertExists().performClick()
        compose.waitForIdle()
        compose.onNode(hasText(BODY_HINT)).assertExists()
        val body = EffectRegistry.inGroup(EffectGroup.BODY)
        assertEquals(20, body.size)
        for (d in body) tile(d.name).assertExists()
        compose.capture("fx15-body-tab")
        // No segmentation model imported in the test graph: a real message, and nothing changes.
        val steps = undoSteps()
        tile("Neon Outline").performClick()
        waitFor { vm.message.value != null }
        assertTrue(vm.message.value!!.text, vm.message.value!!.text.contains("image segmentation model"))
        assertTrue(effectClips().isEmpty())
        assertEquals(steps, undoSteps())
        assertEquals(false, video().bodyMatte)
        // FX-16: an arm and leg effect without the pose model says which model to import; nothing changes.
        vm.dismissMessage()
        tile("Lightning Hands").performClick()
        waitFor { vm.message.value != null }
        assertEquals(NO_POSE_MODEL, vm.message.value!!.text)
        assertTrue(effectClips().isEmpty())
        assertEquals(steps, undoSteps())
        assertEquals(null, video().pose)
        node(STYLE_DONE).performClick(); compose.waitForIdle()
        // A photo has only the Video effects tab.
        val photo = timeline.allClips().map { it.second }.single { it.kind == ClipKind.IMAGE }
        vm.actions.select(photo.id); compose.waitForIdle()
        tool(STYLE_TOOL)
        compose.onNodeWithTag(styleTabTag(ClipStyleTab.VIDEO)).assertExists()
        compose.onNodeWithTag(styleTabTag(ClipStyleTab.BODY)).assertDoesNotExist()
        assertEquals(listOf(ClipStyleTab.VIDEO), vm.style.tabs())
    }
}
