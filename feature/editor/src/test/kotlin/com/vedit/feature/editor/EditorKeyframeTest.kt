package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.FrameMath
import com.vedit.core.model.keyframe.BezierCurve
import com.vedit.core.model.keyframe.KeyChannel
import com.vedit.core.model.keyframe.Easing
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.KeyframeEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.ui.VeditTheme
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
import kotlin.math.abs

/**
 * Keyframes in the editor (KF-06, KF-02, KF-07, KF-08) at the GT 50 Pro's size (1208×2644 px): the diamond
 * in the control row adds and removes, timeline diamonds jump and drag, easing and the curve apply, and
 * keyframes copy and paste.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorKeyframeTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var fm: FrameMath
    private lateinit var videoId: String
    private lateinit var photoId: String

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
        photoId = clips().single { it.kind == ClipKind.IMAGE }.id
        vm.setZoom(15.0)
        vm.setPlayhead(2_000_000)
        vm.actions.select(videoId)
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private fun clips(): List<Clip> = timeline.allClips().map { it.second }.toList()
    private fun video(): Clip = checkNotNull(timeline.clip(videoId))
    private val canvas get() = compose.onNode(hasContentDescription("Timeline,", substring = true))
    private val d get() = compose.density.density

    /** Screen x of timeline time [us] in the timeline canvas, from the fixed centre playhead. */
    private fun x(us: Long): Float {
        val width = canvas.fetchSemanticsNode().size.width.toFloat()
        return width / 2 + ((us - vm.view.value.playheadUs) / 1e6 * vm.view.value.dpPerSecond * d).toFloat()
    }

    /** The diamonds' height on the main track (its first row): ruler 24 dp, then 39 dp into the 48 dp row. */
    private val diamondY get() = (24 + 39) * d

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun add(atUs: Long) = assertTrue(vm.edit { t, f -> KeyframeEdits.add(t, f, videoId, atUs) })

    @Test fun theDiamondButtonAddsAKeyframeAtThePlayheadAndRemovesIt() {
        compose.onNodeWithContentDescription("Add keyframe").performClick()
        compose.waitForIdle()
        val kf = video().keyframes.single()
        assertEquals(2_000_000L, video().startUs + kf.offsetUs)
        // On the keyframe, the diamond is filled and removes it.
        compose.onNodeWithContentDescription("Remove keyframe").performClick()
        compose.waitForIdle()
        assertTrue(video().keyframes.isEmpty())
        compose.onNodeWithContentDescription("Add keyframe").assertExists()
        // Nothing selected: no diamond (it only shows for a clip that can be animated).
        vm.actions.clearSelection(); compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasContentDescription("Add keyframe")).fetchSemanticsNodes().size)
    }

    @Test fun aTimelineDiamondJumpsThePlayheadThereTakesAnEasingAndDrags() {
        add(1_000_000); add(3_000_000)
        compose.waitForIdle()
        canvas.performTouchInput { click(Offset(x(3_000_000), diamondY)) }
        compose.waitForIdle()
        assertEquals("the playhead jumped to the keyframe", 3_000_000L, vm.view.value.playheadUs)
        assertEquals(KeyframeRef(videoId, 3_000_000L), vm.view.value.selectedKeyframe)

        tool("Ease out")
        assertEquals(Easing.EASE_OUT, video().keyframes.last().easing)
        tool("Overshoot")
        assertEquals(Easing.OVERSHOOT, video().keyframes.last().easing)
        tool("Ease in-out")
        assertEquals(Easing.EASE_IN_OUT, video().keyframes.last().easing)

        // Dragged 2 s later, it lands on a frame and stays selected; one undo puts it back.
        val before = timeline
        canvas.performTouchInput { swipe(Offset(x(3_000_000), diamondY), Offset(x(5_000_000), diamondY), 400) }
        compose.waitForIdle()
        val moved = video().keyframes.last()
        assertTrue("moved to ${moved.offsetUs}", abs(moved.offsetUs - 5_000_000) <= 34_000 && fm.isBoundary(moved.offsetUs))
        assertEquals(Easing.EASE_IN_OUT, moved.easing)
        assertEquals(KeyframeRef(videoId, moved.offsetUs), vm.view.value.selectedKeyframe)
        assertEquals(1_000_000L, video().keyframes.first().offsetUs)
        vm.undo(); compose.waitForIdle()
        assertEquals(before, timeline)
    }

    @Test fun theCurveEditorAppliesACustomCurveAndKeyframesCopyAndPaste() {
        add(1_000_000); add(3_000_000)
        compose.waitForIdle()
        canvas.performTouchInput { click(Offset(x(1_000_000), diamondY)) }
        compose.waitForIdle()
        tool("Custom curve")
        compose.onNodeWithTag(CURVE_EDITOR_TAG).assertExists()
        assertEquals("opening the editor keeps the motion", BezierCurve.LINEAR, video().keyframes.first().curve)
        compose.onNode(hasClickAction() and hasText("Smooth")).performScrollTo().performClick()
        compose.waitForIdle()
        val first = video().keyframes.first()
        assertEquals(Easing.CUSTOM, first.easing)
        assertEquals(BezierCurve(0.25, 0.1, 0.25, 1.0), first.curve)
        // KF-10: bound to the segment to the next keyframe; the Overshoot preset and a drag above the square overshoot.
        compose.onNodeWithText("To the next keyframe, 2.00 s later").assertExists()
        compose.onNode(hasClickAction() and hasText("Overshoot")).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(BezierCurve.OVERSHOOT, video().keyframes.first().curve)
        compose.onNodeWithContentDescription("Curve").performTouchInput {
            swipe(Offset(0.64f * width, curveViewY(1.0) * height), Offset(0.7f * width, 0f), 300)
        }
        compose.waitForIdle()
        val dragged = checkNotNull(video().keyframes.first().curve)
        assertTrue("dragged above the square: $dragged", dragged.y2 > 1.5 && dragged.x2 in 0.0..1.0)
        assertEquals("the other point stays", BezierCurve.OVERSHOOT.y1, dragged.y1, 0.0)
        compose.onNodeWithContentDescription("Done with the curve").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(CURVE_EDITOR_TAG)).fetchSemanticsNodes().size)

        // KF-08: copy from the video, paste onto the photo (same offsets from its start).
        tool("Copy keyframes")
        vm.actions.select(photoId); compose.waitForIdle()
        tool("Paste keyframes")
        val photo = checkNotNull(timeline.clip(photoId))
        assertEquals(video().keyframes.map { it.offsetUs }, photo.keyframes.map { it.offsetUs })
        assertEquals(Easing.CUSTOM, photo.keyframes.first().easing)
        vm.undo(); compose.waitForIdle()
        assertTrue(checkNotNull(timeline.clip(photoId)).keyframes.isEmpty())
    }

    /** KF-11: each property has its own diamond in Advanced, keys itself alone, and the keyframe tools work per property. */
    @Test fun eachPropertyHasItsOwnDiamondAndTools() {
        vm.visual.openAdvanced(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Add position keyframe").performClick()
        compose.waitForIdle()
        assertEquals(setOf(KeyChannel.POSITION), video().keyframes.single().only)
        compose.onNodeWithContentDescription("Remove position keyframe").assertExists()
        // Later: moving keys position alone; turning (rotation has no keyframes) just turns the clip.
        vm.setPlayhead(4_000_000); vm.settlePlayhead(); compose.waitForIdle()
        vm.visual.setTransform(x = 0.3); compose.waitForIdle()
        vm.visual.setTransform(rotation = 45.0); compose.waitForIdle()
        assertEquals(2, video().keyframes.size)
        assertTrue(video().keyframes.all { it.only == setOf(KeyChannel.POSITION) })
        assertEquals(45.0, video().visual.rotation, 0.0)
        // Rotation's own diamond joins the keyframe on this frame.
        vm.visual.showTab(TransformTab.ROTATE); compose.waitForIdle()
        compose.onNodeWithContentDescription("Add rotation keyframe").performClick()
        compose.waitForIdle()
        val late = video().keyframes.last()
        assertEquals(setOf(KeyChannel.POSITION, KeyChannel.ROTATION), late.only)
        vm.visual.closeAdvanced(); compose.waitForIdle()

        // The keyframe tools: pick Rotation, give it Overshoot, then delete only its key.
        vm.keyframes.select(videoId, late.offsetUs); compose.waitForIdle()
        tool("Rotation")
        tool("Overshoot")
        val kf = video().keyframes.last()
        assertEquals(Easing.OVERSHOOT, kf.easingFor(KeyChannel.ROTATION).easing)
        assertEquals("position keeps its easing", Easing.LINEAR, kf.easingFor(KeyChannel.POSITION).easing)
        tool("Delete rotation key")
        assertEquals(setOf(KeyChannel.POSITION), video().keyframes.last().only)
        assertEquals(late.offsetUs, vm.view.value.selectedKeyframe?.offsetUs)
    }

    @Test fun deletingTheSelectedKeyframeGoesBackToTheClipTools() {
        add(1_000_000)
        compose.waitForIdle()
        canvas.performTouchInput { click(Offset(x(1_000_000), diamondY)) }
        compose.waitForIdle()
        tool("Delete keyframe")
        assertTrue(video().keyframes.isEmpty())
        assertNull(vm.view.value.selectedKeyframe)
        assertEquals(setOf(videoId), vm.view.value.selection)
    }
}
