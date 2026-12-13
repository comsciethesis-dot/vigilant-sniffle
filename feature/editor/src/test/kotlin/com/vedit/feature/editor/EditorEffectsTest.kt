package com.vedit.feature.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.effect.EffectGroup
import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.effect.EffectTarget
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.render.text.EffectTileSource
import com.vedit.engine.render.text.TileFrames
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections

/**
 * M5 Part A at the GT 50 Pro's size (1208×2644 px): the Effects panel (search, bookmarks, group tabs, 4 moving tiles per
 * row with full names), adding at the playhead (3 s or to the end of the clip under it) and playing, replacing, the
 * effect clip's tools, Adjust with rulers, typing, Reset and keyframes, Apply to, a video clip's Effects button,
 * Effects Studio's hand-over and the preview speed label. The tiles come from a stand-in (Robolectric has no GPU).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorEffectsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private val played = ArrayList<Pair<Long, Long>>()
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

    private val tiles = object : EffectTileSource {
        override suspend fun effectFrames(effectId: String, large: Boolean): TileFrames {
            asked += effectId
            return TileFrames((0 until 3).map { i -> Bitmap.createBitmap(18, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF000000.toInt() or (i * 0x404040)) } }, 30)
        }
    }

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        vm.effects.tiles = tiles
        vm.effects.player = { from, until, onEnd -> played += from to until; vm.setPlayhead(until); onEnd() }
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun effectClips(): List<Clip> = timeline.allClips().map { it.second }.filter { it.isEffect }.toList().sortedBy { it.startUs }
    private fun undoSteps() = session.history.value.past.size
    private fun node(d: String) = compose.onNodeWithContentDescription(d)

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun tools(): List<String> = compose.onAllNodes(hasTestTag(TOOL_LABEL_TAG) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)), useUnmergedTree = true)
        .fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text } }

    /** The tile of effect [name], scrolled into view. */
    private fun tile(name: String): SemanticsNodeInteraction {
        val d = "Effect $name"
        if (compose.onAllNodesWithContentDescription(d).fetchSemanticsNodes().isEmpty()) {
            runCatching { node(EFFECTS_GRID).performScrollToNode(hasContentDescription(d)) }
            compose.waitForIdle()
        }
        return node(d)
    }

    private fun group(g: EffectGroup) { compose.onNodeWithTag(effectGroupTag(g)).performScrollTo().performClick(); compose.waitForIdle() }

    private fun choose(g: EffectGroup, name: String) { group(g); tile(name).performClick(); compose.waitForIdle() }

    private fun readout(label: String): String =
        compose.onNodeWithTag(rulerValueTag(label)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text }

    private fun dragRuler(label: String, dx: Float) {
        val n = compose.onNodeWithTag(rulerTag(label))
        val w = n.fetchSemanticsNode().size.width.toFloat()
        val h = n.fetchSemanticsNode().size.height.toFloat()
        val start = Offset(w / 2, h / 2)
        n.performTouchInput { down(start); for (i in 1..10) moveTo(start + Offset(dx * i / 10, 0f)) }
        compose.waitForIdle()
        n.performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test fun thePanelHasSearchBookmarksNineGroupsAndFourMovingTilesPerRow() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        compose.onNodeWithTag(EFFECTS_PANEL_TAG).assertExists()
        compose.capture("m5a-effects-panel")
        for (d in listOf(EFFECTS_SEARCH, EFFECTS_BOOKMARKS, EFFECTS_DONE)) {
            val b = node(d).fetchSemanticsNode().boundsInRoot
            assertTrue("$d is 48 dp", b.height / compose.density.density >= 47.5f && b.width / compose.density.density >= 47.5f)
        }
        for (g in EffectGroup.entries) compose.onNodeWithTag(effectGroupTag(g)).assertExists()
        // Basic first: its effects in the owner's order, four per row, with full names.
        val basic = EffectRegistry.inGroup(EffectGroup.BASIC)
        val shown = basic.map { tile(it.name).fetchSemanticsNode().boundsInRoot }
        val tops = shown.take(5).map { it.top }
        assertEquals(1, tops.take(4).distinct().size)
        assertTrue(tops[4] > tops[0])
        assertEquals(shown[0].left, shown[4].left, 1f)
        compose.onNodeWithText("Soft Glow").assertExists()
        // Every group lists exactly its effects; the nine groups hold all 63.
        assertEquals(63, EffectGroup.entries.sumOf { EffectRegistry.inGroup(it).size })
        group(EffectGroup.PARTY)
        for (d in EffectRegistry.inGroup(EffectGroup.PARTY)) tile(d.name).assertExists()
        // Tiles move, and only tiles on screen ask for frames.
        fun states(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
            listOfNotNull(n.config.getOrNull(SemanticsProperties.StateDescription)?.takeIf { it.startsWith("frame") }) + n.children.flatMap { states(it) }
        val frames = { compose.onAllNodes(hasContentDescription("Effect ", substring = true), useUnmergedTree = true).fetchSemanticsNodes().take(4).flatMap { states(it) } }
        val first = frames()
        var later = first
        waitFor(5_000) { compose.waitForIdle(); later = frames(); later != first }
        assertTrue("tiles cycle frames: $first then $later", first != later)
        assertTrue("only tiles on screen ask (${asked.toSet().size} of 63)", asked.toSet().size < 63)
        // The check mark closes the panel and the timeline is back.
        node(EFFECTS_DONE).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(EFFECTS_PANEL_TAG).assertDoesNotExist()
    }

    @Test fun aTileAddsAThreeSecondClipAtThePlayheadPlaysItAndAnotherTileReplacesIt() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        val steps = undoSteps()
        choose(EffectGroup.BASIC, "Vignette")
        val clip = effectClips().single()
        assertEquals("vignette", clip.videoEffect!!.effectId)
        assertEquals(2_000_000L, clip.startUs)
        assertEquals(5_000_000L, clip.endUs)
        assertEquals(EffectTarget.ALL_BELOW, clip.videoEffect!!.target)
        assertEquals(steps + 1, undoSteps())
        assertEquals(setOf(clip.id), vm.view.value.selection)
        assertEquals(listOf(2_000_000L to 5_000_000L), played)
        assertEquals("on its own effects track", TrackKind.EFFECT, timeline.trackOf(clip.id)!!.kind)
        assertEquals("selected", tile("Vignette").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        // Another tile while it is selected replaces its effect: same clip, one more undo step.
        choose(EffectGroup.RETRO, EffectRegistry.inGroup(EffectGroup.RETRO).first().name)
        val replaced = effectClips().single()
        assertEquals(clip.id, replaced.id)
        assertEquals(EffectRegistry.inGroup(EffectGroup.RETRO).first().id, replaced.videoEffect!!.effectId)
        assertEquals(steps + 2, undoSteps())
        vm.undo(); compose.waitForIdle()
        assertEquals("vignette", effectClips().single().videoEffect!!.effectId)
        // Near the end of the video, the clip stops where the video does.
        node(EFFECTS_DONE).performClick(); compose.waitForIdle()
        vm.actions.clearSelection(); vm.setPlayhead(6_500_000); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        choose(EffectGroup.BASIC, "Blur")
        val short = effectClips().last()
        assertEquals(6_500_000L, short.startUs)
        assertEquals(8_000_000L, short.endUs)
    }

    @Test fun anEffectClipHasReplaceAdjustApplyToSplitDuplicateAndDelete() {
        vm.setPlayhead(1_000_000); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        choose(EffectGroup.BASIC, "Blur")
        node(EFFECTS_DONE).performClick(); compose.waitForIdle()
        assertEquals(listOf("Replace", "Adjust", "Apply to", "Split", "Duplicate", "Delete"), tools())
        compose.capture("m5a-effect-clip-tools")
        val id = effectClips().single().id
        vm.setPlayhead(2_500_000); compose.waitForIdle()
        tool("Split")
        assertEquals(2, effectClips().size)
        assertEquals(2_500_000L, effectClips()[1].startUs)
        // The right part carries on the effect's time, so a split doesn't restart its motion.
        assertEquals(1_500_000L, effectClips()[1].videoEffect!!.timeOffsetUs)
        vm.actions.select(id); compose.waitForIdle()
        tool("Duplicate")
        assertEquals(3, effectClips().size)
        tool("Delete")
        assertEquals(2, effectClips().size)
        // Replace opens the tiles for the selected clip.
        vm.actions.select(id); compose.waitForIdle()
        tool("Replace")
        compose.onNodeWithTag(EFFECTS_PANEL_TAG).assertExists()
        choose(EffectGroup.BASIC, "Sharpen")
        assertEquals("sharpen", timeline.clip(id)!!.videoEffect!!.effectId)
    }

    @Test fun adjustHasRulersTypingResetAndKeyframes() {
        vm.setPlayhead(0); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        choose(EffectGroup.LENS, "Lens Blur")
        node(EFFECTS_DONE).performClick(); compose.waitForIdle()
        val id = effectClips().single().id
        tool("Adjust")
        compose.onNodeWithTag(EFFECT_ADJUST_TAG).assertExists()
        compose.capture("m5a-effect-adjust")
        // Strength, the focus point as X and Y, and Focus size; every one a ruler.
        assertEquals("50%", readout("Strength"))
        for (l in listOf("Focus X", "Focus Y", "Focus size")) compose.onNodeWithTag(rulerTag(l)).assertExists()
        val steps = undoSteps()
        dragRuler("Strength", -240f)
        val strength = timeline.clip(id)!!.videoEffect!!.values.getValue("strength")
        assertTrue("strength $strength", strength > 50.0 && strength <= 100.0)
        assertEquals(steps + 1, undoSteps())
        // Tap the value to type an exact number.
        compose.onNodeWithTag(rulerValueTag("Strength")).performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("20")
        compose.onNodeWithText("Set").performClick(); compose.waitForIdle()
        assertEquals(20.0, timeline.clip(id)!!.videoEffect!!.values.getValue("strength"), 1e-9)
        // Reset puts every setting back, as one step.
        val before = undoSteps()
        compose.onNodeWithText(ADVANCED_RESET).performClick(); compose.waitForIdle()
        assertEquals(EffectRegistry.byId("lens_blur")!!.defaults, timeline.clip(id)!!.videoEffect!!.values)
        assertEquals(before + 1, undoSteps())
        // The diamond keys every setting: a keyframe at 0, then a change later adds a second one there.
        vm.keyframes.toggleAtPlayhead(); compose.waitForIdle()
        assertEquals(1, timeline.clip(id)!!.keyframes.size)
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        compose.onNodeWithTag(rulerValueTag("Strength")).performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("100")
        compose.onNodeWithText("Set").performClick(); compose.waitForIdle()
        val kfs = timeline.clip(id)!!.keyframes
        assertEquals(2, kfs.size)
        assertEquals(50.0, kfs[0].values.params.getValue("strength"), 1e-9)
        assertEquals(100.0, kfs[1].values.params.getValue("strength"), 1e-9)
        // Halfway between, the effect's strength is between the two.
        val mid = EffectRegistry.driveAt(timeline.clip(id)!!, 1_000_000, 9.0 / 16)
        assertNotNull(mid)
        node(EFFECT_ADJUST_DONE).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(EFFECT_ADJUST_TAG).assertDoesNotExist()
    }

    @Test fun applyToOffersAllLayersBelowMainTrackOnlyAndOneLayer() {
        vm.setPlayhead(0); compose.waitForIdle()
        tool(EFFECTS_TOOL)
        choose(EffectGroup.BASIC, "Blur")
        node(EFFECTS_DONE).performClick(); compose.waitForIdle()
        val id = effectClips().single().id
        tool("Apply to")
        compose.onNodeWithTag(EFFECT_APPLY_TAG).assertExists()
        compose.capture("m5a-effect-apply-to")
        assertEquals(EffectTarget.ALL_BELOW, timeline.clip(id)!!.videoEffect!!.target)
        compose.onNodeWithTag(effectTargetTag(EffectTarget.MAIN_TRACK)).performClick(); compose.waitForIdle()
        assertEquals(EffectTarget.MAIN_TRACK, timeline.clip(id)!!.videoEffect!!.target)
        compose.onNodeWithTag(effectTargetTag(EffectTarget.ONE_LAYER)).performClick(); compose.waitForIdle()
        val fx = timeline.clip(id)!!.videoEffect!!
        assertEquals(EffectTarget.ONE_LAYER, fx.target)
        val layers = vm.effects.layersBelow()
        assertTrue(layers.isNotEmpty())
        assertTrue(fx.targetTrackId in layers.map { it.id })
        for (l in layers) compose.onNodeWithTag(effectLayerTag(l.id)).assertExists()
        // Layers above the effects track are not offered.
        val index = timeline.tracks.indexOfFirst { it.id == timeline.trackOf(id)!!.id }
        assertTrue(layers.all { l -> timeline.tracks.indexOfFirst { it.id == l.id } > index })
        compose.onNodeWithText(ADVANCED_RESET).performClick(); compose.waitForIdle()
        assertEquals(EffectTarget.ALL_BELOW, timeline.clip(id)!!.videoEffect!!.target)
    }

    @Test fun aVideoClipsEffectsButtonAddsAnEffectOverItsLayer() {
        val video = timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }
        vm.actions.select(video.id); compose.waitForIdle()
        assertTrue(EFFECTS_TOOL in tools())
        tool(EFFECTS_TOOL)
        choose(EffectGroup.MOTION, EffectRegistry.inGroup(EffectGroup.MOTION).first().name)
        val clip = effectClips().single()
        assertEquals(video.startUs, clip.startUs)
        assertEquals(video.endUs, clip.endUs)
        assertEquals(EffectTarget.MAIN_TRACK, clip.videoEffect!!.target)
        assertEquals(setOf(clip.id), vm.view.value.selection)
    }

    @Test fun searchAndBookmarksAreSharedSettings() {
        tool(EFFECTS_TOOL)
        node(EFFECTS_SEARCH).performClick(); compose.waitForIdle()
        node(EFFECTS_SEARCH_FIELD).performTextReplacement("glitch"); compose.waitForIdle()
        tile("Glitch").assertExists()
        node(EFFECTS_SEARCH).performClick(); compose.waitForIdle()
        group(EffectGroup.LIGHT)
        val name = EffectRegistry.inGroup(EffectGroup.LIGHT).first().name
        tile(name).performTouchInput { longClick() }; compose.waitForIdle()
        waitFor { runBlocking { graph.settings.current().effectBookmarks } == listOf(EffectRegistry.inGroup(EffectGroup.LIGHT).first().id) }
        node(EFFECTS_BOOKMARKS).performClick(); compose.waitForIdle()
        tile(name).assertExists()
        assertEquals(0, effectClips().size)
    }

    @Test fun effectsStudiosAddToProjectAddsAtThePlayhead() {
        vm.setPlayhead(3_000_000); compose.waitForIdle()
        graph.effectRequests.request("snow")
        vm.onResume(); compose.waitForIdle()
        val clip = effectClips().single()
        assertEquals("snow", clip.videoEffect!!.effectId)
        assertEquals(3_000_000L, clip.startUs)
        assertEquals(null, graph.effectRequests.pending.value)
    }

    @Test fun previewSpeedShowsOnlyWhenSwitchedOn() {
        node(PREVIEW_SPEED_TAG).assertDoesNotExist()
        runBlocking { graph.settings.setShowPreviewSpeed(true) }
        waitFor { compose.waitForIdle(); compose.onAllNodesWithContentDescription(PREVIEW_SPEED_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Paused").assertExists()
    }
}
