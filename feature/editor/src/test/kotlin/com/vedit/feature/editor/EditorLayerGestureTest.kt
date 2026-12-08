package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.render.text.TextRenderer
import com.vedit.engine.render.text.TextSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.cos
import kotlin.math.sin

/**
 * M3 Part B2 at the GT 50 Pro's size (1208×2644 px): the Layer sub-level and its undo, layer numbers and
 * drag-to-reorder on the track headers, and gestures anywhere on the preview for the selected clip
 * (pinch, twist, one-finger drag away from the clip; a tap selects or deselects).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorLayerGestureTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var textId: String

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        // The sample's song is offline; its relink card would sit over the preview.
        val song = timeline.allClips().map { it.second }.single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> com.vedit.core.model.timeline.ClipEdits.delete(t, setOf(song)) })
        vm.setPlayhead(2_000_000)
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
        vm.text.addText(); compose.waitForIdle()
        vm.text.closeSheet(); compose.waitForIdle()
        textId = timeline.allClips().map { it.second }.single { it.kind == ClipKind.TEXT }.id
        assertEquals(setOf(textId), vm.view.value.selection)
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun text(): Clip = checkNotNull(timeline.clip(textId))
    private fun layerOf(id: String) = timeline.tracks.filter { it.kind.isVisual }.indexOf(timeline.trackOf(id))
    private fun visualKinds() = timeline.tracks.filter { it.kind.isVisual }.map { it.kind }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun preview() = compose.onNode(hasContentDescription("Preview"))

    /** A canvas point (0..1) in the preview's own coordinates. */
    private fun onCanvas(fx: Float, fy: Float): Offset {
        val canvas = compose.onNode(hasContentDescription("Canvas ", substring = true)).fetchSemanticsNode().boundsInRoot
        val preview = preview().fetchSemanticsNode().boundsInRoot
        return Offset(canvas.left + canvas.width * fx, canvas.top + canvas.height * fy) - preview.topLeft
    }

    /**
     * The text's box on the canvas (as fractions, centred) from the renderer that draws it: the gesture
     * points used here are well outside it.
     */
    private fun assertAwayFromText(points: List<Pair<Float, Float>>) {
        val res = session.manifest.value.settings.resolution
        val c = text()
        val spec = TextSpec(c.text!!, c.textStyle!!, TextRenderer.wrapWidth(res.width, res.height))
        val block = vm.text.renderer.block(spec)
        val k = TextRenderer.canvasScale(res.width, res.height)
        val halfW = (block.width * k / res.width / 2).toFloat()
        val halfH = (block.height * k / res.height / 2).toFloat()
        assertTrue("the text is small: $halfW × $halfH", halfW < 0.2f && halfH < 0.1f)
        for ((fx, fy) in points) assertTrue("($fx, $fy) is away from the text", kotlin.math.abs(fx - 0.5f) > halfW + 0.05f || kotlin.math.abs(fy - 0.5f) > halfH + 0.05f)
    }

    @Test fun layerMovesWorkAndOneUndoReversesEach() {
        assertEquals(listOf(TrackKind.TEXT, TrackKind.VIDEO), visualKinds())
        tool("Layer")
        for (label in listOf("Bring forward", "Send backward", "Bring to front", "Send to back")) {
            compose.onNode(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo()
        }
        tool("Send backward")
        assertEquals("the text is now under the video", listOf(TrackKind.VIDEO, TrackKind.TEXT), visualKinds())
        assertEquals(setOf(textId), vm.view.value.selection)
        val header = timeline.trackOf(textId)!!.name
        assertEquals("layer 2 of 2", compose.onNodeWithContentDescription("$header options").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        vm.undo(); compose.waitForIdle()
        assertEquals(0, layerOf(textId))
        tool("Bring to front")
        assertTrue(vm.message.value!!.text.contains("already in front"))
        tool("Send to back")
        assertEquals(1, layerOf(textId))
        tool("Bring to front")
        assertEquals(0, layerOf(textId))
        assertEquals("layer 1 of 2, in front", compose.onNodeWithContentDescription("$header options").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        vm.undo(); compose.waitForIdle()
        assertEquals(1, layerOf(textId))
    }

    @Test fun draggingATrackHeaderReordersTheLayersInOneStep() {
        val header = compose.onNodeWithContentDescription("${timeline.trackOf(textId)!!.name} options")
        header.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            for (i in 1..10) moveBy(Offset(0f, height * 0.2f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(TrackKind.VIDEO, TrackKind.TEXT), visualKinds())
        assertEquals("audio stays below the layers", TrackKind.AUDIO, timeline.tracks.last().kind)
        vm.undo(); compose.waitForIdle()
        assertEquals(listOf(TrackKind.TEXT, TrackKind.VIDEO), visualKinds())
    }

    @Test fun aPinchAwayFromTheSelectedClipScalesItAroundTheFingers() {
        val a0 = onCanvas(0.3f, 0.85f); val b0 = onCanvas(0.5f, 0.85f)
        val a1 = onCanvas(0.15f, 0.85f); val b1 = onCanvas(0.65f, 0.85f)
        assertAwayFromText(listOf(0.3f to 0.85f, 0.5f to 0.85f))
        preview().performTouchInput { pinch(a0, a1, b0, b1) }
        compose.waitForIdle()
        assertEquals("the tap didn't select anything else", setOf(textId), vm.view.value.selection)
        assertTrue("scale grew: ${text().visual.scale}", text().visual.scale > 1.8)
        // The pivot is the fingers' midpoint (below the text), so the text moves away from it, upwards.
        assertTrue("moved up from the pivot: ${text().visual.y}", text().visual.y < -0.1)
        vm.undo(); compose.waitForIdle()
        assertEquals("one undo step for the whole gesture", ClipVisual.DEFAULT, text().visual)
    }

    @Test fun aTwoFingerTwistAwayFromTheClipRotatesIt() {
        val c = onCanvas(0.5f, 0.85f)
        val r = 120f
        fun at(deg: Double) = c + Offset((r * cos(Math.toRadians(deg))).toFloat(), (r * sin(Math.toRadians(deg))).toFloat())
        assertAwayFromText(listOf(0.5f to 0.85f))
        preview().performTouchInput {
            down(0, at(180.0)); down(1, at(0.0))
            for (step in 1..10) { updatePointerTo(0, at(180.0 + step * 3.0)); updatePointerTo(1, at(step * 3.0)); move() }
            up(0); up(1)
        }
        compose.waitForIdle()
        assertEquals(30.0, text().visual.rotation, 1.5)
        vm.undo(); compose.waitForIdle()
        assertEquals(0.0, text().visual.rotation, 1e-9)
    }

    @Test fun aOneFingerDragAnywhereMovesTheSelectedClip() {
        val from = onCanvas(0.15f, 0.2f)
        assertAwayFromText(listOf(0.15f to 0.2f))
        preview().performTouchInput {
            down(from)
            for (i in 1..10) moveTo(from + Offset(14f * i, 9f * i))
            up()
        }
        compose.waitForIdle()
        assertEquals(setOf(textId), vm.view.value.selection)
        assertTrue("x moved right: ${text().visual.x}", text().visual.x > 0.05)
        assertTrue("y moved down: ${text().visual.y}", text().visual.y > 0.03)
        vm.undo(); compose.waitForIdle()
        assertEquals(ClipVisual.DEFAULT, text().visual)
    }

    @Test fun aTapSelectsTheClipUnderItAndOnEmptyCanvasDeselects() {
        val video = timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }.id
        val away = onCanvas(0.15f, 0.2f)
        preview().performTouchInput { click(away) }
        compose.waitForIdle()
        assertEquals("a tap is not a move", ClipVisual.DEFAULT, text().visual)
        assertEquals(setOf(video), vm.view.value.selection)
        // Between the video (0–8 s) and the photo (10–15 s) the canvas is empty.
        vm.setPlayhead(9_000_000); compose.waitForIdle()
        preview().performTouchInput { click(onCanvas(0.5f, 0.5f)) }
        compose.waitForIdle()
        assertTrue(vm.view.value.selection.isEmpty())
    }
}
