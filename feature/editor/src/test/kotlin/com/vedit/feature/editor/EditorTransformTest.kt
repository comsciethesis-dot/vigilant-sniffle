package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.visual.ClipVisual
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * M3 Part C2 at the GT 50 Pro's size (1208×2644 px): the twist's angle readout and its commit into the keyframe
 * at the playhead, the Transform sub-toolbar (Rotate, Mirror, Advanced) and the Advanced panel's tabs, tick
 * rulers, typed values, Reset and check mark. The video on the main track is animated like the owner's overlay:
 * keyframes at 0 s (100%) and 3 s (50%); the playhead stops a little before the 3 s keyframe, as after a
 * stopped fling on the phone.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorTransformTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var fm: FrameMath
    private lateinit var videoId: String

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        fm = FrameMath(session.manifest.value.settings.frameRate)
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        videoId = clips().single { it.kind == ClipKind.VIDEO }.id
        assertTrue(vm.edit { t, f -> KeyframeEdits.add(t, f, videoId, 0) })
        assertTrue(vm.edit { t, f -> KeyframeEdits.setVisualAt(t, f, listOf(videoId), KF_US) { it.copy(scale = 0.5) } })
        vm.setPlayhead(PLAYHEAD_US)
        vm.actions.select(videoId)
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun clips(): List<Clip> = timeline.allClips().map { it.second }.toList()
    private fun video(): Clip = checkNotNull(timeline.clip(videoId))
    /** The 3 s keyframe's values (what playback and export draw there). */
    private fun kf(): ClipVisual = video().keyframes.single { it.offsetUs == KF_US }.values.applyTo(video().visual)
    private fun shown(): ClipVisual = checkNotNull(vm.visual.lookOf(videoId))
    private val preview get() = compose.onNodeWithContentDescription(CLIP_BOUNDS_DESCRIPTION)

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun canvasCentre(): Offset {
        val canvasNode = compose.onNode(hasContentDescription("Canvas ", substring = true)).fetchSemanticsNode()
        return canvasNode.boundsInRoot.center - preview.fetchSemanticsNode().boundsInRoot.topLeft
    }

    private fun readout(label: String): String =
        compose.onNodeWithTag(rulerValueTag(label)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text }

    /** Drags ruler [label] by [dx] pixels; [whileDown] runs with the finger still on it. */
    private fun dragRuler(label: String, dx: Float, whileDown: () -> Unit = {}) {
        val node = compose.onNodeWithTag(rulerTag(label))
        val w = node.fetchSemanticsNode().size.width.toFloat()
        val h = node.fetchSemanticsNode().size.height.toFloat()
        val start = Offset(w / 2, h / 2)
        node.performTouchInput { down(start); for (i in 1..10) moveTo(start + Offset(dx * i / 10, 0f)) }
        compose.waitForIdle()
        whileDown()
        node.performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test fun twistingShowsTheAngleAndTheValueSurvivesLiftingTheFingers() {
        assertEquals("the diamond is filled half a frame from the keyframe", true, vm.keyframes.onKeyframe(video()))
        val c = canvasCentre()
        val r = 150f
        fun at(deg: Double) = c + Offset((r * cos(Math.toRadians(deg))).toFloat(), (r * sin(Math.toRadians(deg))).toFloat())
        // A turn and a quarter: 150 steps of 3°.
        preview.performTouchInput {
            down(0, at(180.0)); down(1, at(0.0))
            for (step in 1..150) { val a = step * 3.0; updatePointerTo(0, at(180.0 + a)); updatePointerTo(1, at(a)); move() }
        }
        compose.waitForIdle()
        val angle = compose.onNodeWithTag(TWIST_ANGLE_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text }
        assertEquals("the angle counts past 360 and snaps to 450", "450.0°", angle)
        preview.performTouchInput { up(0); up(1) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(TWIST_ANGLE_TAG)).fetchSemanticsNodes().size)
        // Saved into the 3 s keyframe (no extra keyframe a frame early), and shown after the fingers lift.
        assertEquals(2, video().keyframes.size)
        assertEquals(450.0, kf().rotation, 0.0)
        assertEquals("the twist keeps the size (the fingers stay the same distance apart)", 0.5, kf().scale, 1e-3)
        assertEquals(450.0, shown().rotation, 0.0)
        compose.mainClock.advanceTimeBy(3_000); compose.waitForIdle() // past the autosave
        assertEquals(450.0, shown().rotation, 0.0)
        vm.undo(); compose.waitForIdle()
        assertEquals("one undo step", 0.0, kf().rotation, 0.0)
    }

    @Test fun transformShowsRotateMirrorAndAdvancedAndRotateAndMirrorStay() {
        tool("Transform")
        compose.onNodeWithContentDescription(TOOLBAR_BACK).assertExistsAndIs()
        for (label in listOf("Rotate", "Mirror", "Advanced")) compose.onNode(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).assertExistsAndIs()
        // Rotate adds 90 each tap, into the keyframe at the playhead; four taps make 360, not 0.
        tool("Rotate")
        assertEquals(90.0, kf().rotation, 0.0)
        assertEquals(90.0, video().visualAt(vm.view.value.playheadUs).rotation, 1.0) // what the preview draws
        compose.mainClock.advanceTimeBy(3_000); compose.waitForIdle()
        assertEquals("it stays", 90.0, shown().rotation, 0.0)
        repeat(3) { tool("Rotate") }
        assertEquals(360.0, kf().rotation, 0.0)
        assertEquals(2, video().keyframes.size)
        // Mirror flips left-right and back; each is one undo step.
        tool("Mirror")
        assertTrue(video().visual.flipH)
        tool("Mirror")
        assertTrue(!video().visual.flipH)
        vm.undo(); compose.waitForIdle()
        assertTrue(video().visual.flipH)
        vm.undo(); compose.waitForIdle()
        assertTrue(!video().visual.flipH)
        assertEquals(360.0, kf().rotation, 0.0)
    }

    /** KF-11: Advanced is on the clip bar itself, not only inside Transform, and opens the same panel. */
    @Test fun advancedIsOnTheClipBarAndOpensThePanel() {
        compose.onNode(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText("Advanced")).performScrollTo().assertExistsAndIs()
        tool("Advanced")
        compose.onNodeWithTag(TRANSFORM_PANEL_TAG).assertExistsAndIs()
        for (tab in TransformTab.entries) compose.onNode(hasText(tab.label) and hasAnyAncestor(hasTestTag(TRANSFORM_PANEL_TAG))).assertExistsAndIs()
        compose.onNodeWithContentDescription(ADVANCED_DONE).performClick(); compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(TRANSFORM_PANEL_TAG)).fetchSemanticsNodes().size)
        assertEquals(setOf(videoId), vm.view.value.selection)
    }

    @Test fun advancedHasThreeTabsAndEachRulerDragsLiveIntoTheKeyframe() {
        tool("Transform"); tool("Advanced")
        compose.onNodeWithTag(TRANSFORM_PANEL_TAG).assertExistsAndIs()
        for (tab in TransformTab.entries) compose.onNode(hasText(tab.label) and hasAnyAncestor(hasTestTag(TRANSFORM_PANEL_TAG))).assertExistsAndIs()
        // The keyframe diamond stays in the control row while the panel is open.
        compose.onNodeWithContentDescription("Remove keyframe").assertExistsAndIs()

        // Position: X and Y.
        val before = session.history.value
        dragRuler(RULER_X, -300f) {
            assertNotNull("shown live while dragging", vm.live.value)
            assertTrue("x moves live: ${shown().x}", shown().x > 0.05)
            assertNotEquals("0", readout(RULER_X))
        }
        assertNull(vm.live.value)
        assertTrue(kf().x > 0.05)
        assertEquals(tenths(kf().x * 100), readout(RULER_X))
        dragRuler(RULER_Y, -200f)
        assertTrue("dragging Y up moves the clip up: ${kf().y}", kf().y < -0.03)
        assertEquals(2, video().keyframes.size)
        vm.undo(); vm.undo(); compose.waitForIdle()
        assertEquals("one undo step per drag", before.present, session.history.value.present)

        // Zoom.
        compose.onNode(hasText("Zoom") and hasAnyAncestor(hasTestTag(TRANSFORM_PANEL_TAG))).performClick(); compose.waitForIdle()
        dragRuler(RULER_ZOOM, -300f) { assertTrue("zoom live: ${shown().scale}", shown().scale > 0.6) }
        assertTrue(kf().scale > 0.6)
        assertEquals("${tenths(kf().scale * 100)}%", readout(RULER_ZOOM))

        // Rotate: counts past 360; the readout shows turns.
        compose.onNode(hasText("Rotate") and hasAnyAncestor(hasTestTag(TRANSFORM_PANEL_TAG))).performClick(); compose.waitForIdle()
        dragRuler(RULER_ROTATE, -400f) { assertTrue("rotation live: ${shown().rotation}", shown().rotation > 15.0) } // 1° per 5 dp: about 24° for 400 px after touch slop
        assertTrue(kf().rotation > 15.0)
        assertEquals(com.vedit.core.model.visual.RotationText.readout(kf().rotation), readout(RULER_ROTATE))
        // Typing 2223 shows "6x 63°".
        compose.onNodeWithTag(rulerValueTag(RULER_ROTATE)).performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("2223")
        compose.onNode(hasText("Set") and hasClickAction()).performClick(); compose.waitForIdle()
        assertEquals(2223.0, kf().rotation, 0.0)
        assertEquals("6x 63°", readout(RULER_ROTATE))
        assertEquals(2, video().keyframes.size)
    }

    @Test fun resetRestoresTheCurrentTabAndTheCheckMarkAndBackCloseKeepingChanges() {
        tool("Transform"); tool("Advanced")
        dragRuler(RULER_X, -300f)
        compose.onNode(hasText("Zoom") and hasAnyAncestor(hasTestTag(TRANSFORM_PANEL_TAG))).performClick(); compose.waitForIdle()
        dragRuler(RULER_ZOOM, -300f)
        val x = kf().x
        assertTrue(x > 0.05)
        // Reset on Zoom: back to 100%, Position untouched; one undo step.
        compose.onNode(hasText(ADVANCED_RESET) and hasClickAction()).performClick(); compose.waitForIdle()
        assertEquals(1.0, kf().scale, 0.0)
        assertEquals(x, kf().x, 0.0)
        assertEquals("100%", readout(RULER_ZOOM))
        vm.undo(); compose.waitForIdle()
        assertTrue(kf().scale > 0.6)
        vm.redo(); compose.waitForIdle()
        // Reset on Position.
        compose.onNode(hasText("Position") and hasAnyAncestor(hasTestTag(TRANSFORM_PANEL_TAG))).performClick(); compose.waitForIdle()
        compose.onNode(hasText(ADVANCED_RESET) and hasClickAction()).performClick(); compose.waitForIdle()
        assertEquals(0.0, kf().x, 0.0)
        assertEquals(0.0, kf().y, 0.0)
        // The check mark closes the panel and keeps the changes; the Transform tools are back.
        dragRuler(RULER_X, 200f)
        val kept = kf()
        compose.onNodeWithContentDescription(ADVANCED_DONE).performClick(); compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(TRANSFORM_PANEL_TAG)).fetchSemanticsNodes().size)
        compose.onNode(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText("Advanced")).assertExistsAndIs()
        assertEquals(kept, kf())
        // The system back gesture does the same.
        tool("Advanced")
        compose.onNodeWithTag(TRANSFORM_PANEL_TAG).assertExistsAndIs()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(TRANSFORM_PANEL_TAG)).fetchSemanticsNodes().size)
        assertEquals(kept, kf())
        assertEquals(setOf(videoId), vm.view.value.selection)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsAndIs() { assertExists() }

    private companion object {
        const val KF_US = 3_000_000L
        /** 12 ms before the 3 s keyframe's frame start (under half a 30 fps frame). */
        const val PLAYHEAD_US = KF_US - 12_000L
    }
}
