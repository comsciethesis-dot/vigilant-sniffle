package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import kotlin.math.cos
import kotlin.math.sin

/**
 * On-preview transform gestures and the clip sub-levels (VID-02..VID-10, M3 Part A) on Robolectric at
 * the phone's portrait size (1208×2644 px): real touch input on the preview, results read back from the
 * project's timeline and undo history.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorVisualTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private lateinit var videoId: String

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        videoId = session.manifest.value.timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }.id
        // The sample's song is offline; its relink card would sit over the middle of the preview.
        val song = session.manifest.value.timeline.allClips().map { it.second }.single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> com.vedit.core.model.timeline.ClipEdits.delete(t, setOf(song)) })
        vm.setPlayhead(2_000_000)
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
    }

    @After fun tearDown() = graph.close()

    private fun clip(): Clip = checkNotNull(session.manifest.value.timeline.clip(videoId))
    private val look: ClipVisual get() = clip().visual
    private val preview get() = compose.onNodeWithContentDescription(CLIP_BOUNDS_DESCRIPTION)

    private fun selectVideo() {
        vm.actions.select(videoId)
        compose.waitForIdle()
    }

    private fun tool(text: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(text)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription(TOOLBAR_BACK).performClick()
        compose.waitForIdle()
    }

    /** Centre of the canvas in the preview's own coordinates. */
    private fun canvasCentre(): Offset {
        val canvasNode = compose.onNode(hasContentDescription("Canvas ", substring = true)).fetchSemanticsNode()
        val previewNode = preview.fetchSemanticsNode()
        return canvasNode.boundsInRoot.center - previewNode.boundsInRoot.topLeft
    }

    @Test fun selectingAClipShowsItsBoundingBox() {
        compose.onAllNodesWithContentDescription(CLIP_BOUNDS_DESCRIPTION).assertCountEquals(0)
        selectVideo()
        compose.onAllNodesWithContentDescription(CLIP_BOUNDS_DESCRIPTION).assertCountEquals(1)
        vm.actions.clearSelection()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription(CLIP_BOUNDS_DESCRIPTION).assertCountEquals(0)
    }

    @Test fun dragMovesTheClipAndOneUndoReversesTheWholeGesture() {
        selectVideo()
        val before = session.history.value
        val c = canvasCentre()
        preview.performTouchInput {
            down(c)
            for (i in 1..10) moveTo(c + Offset(15f * i, 8f * i))
            up()
        }
        compose.waitForIdle()
        assertTrue("x moved right: ${look.x}", look.x > 0.05)
        assertTrue("y moved down: ${look.y}", look.y > 0.03)
        vm.undo()
        compose.waitForIdle()
        assertEquals(ClipVisual.DEFAULT, look)
        assertEquals(before.canUndo, session.history.value.canUndo)
    }

    @Test fun pinchScalesTheClip() {
        selectVideo()
        val c = canvasCentre()
        preview.performTouchInput {
            pinch(c - Offset(60f, 0f), c - Offset(180f, 0f), c + Offset(60f, 0f), c + Offset(180f, 0f))
        }
        compose.waitForIdle()
        assertTrue("scale grew: ${look.scale}", look.scale > 2.0)
        vm.undo()
        compose.waitForIdle()
        assertEquals(1.0, look.scale, 1e-9)
    }

    @Test fun twoFingerTwistRotatesTheClip() {
        selectVideo()
        val c = canvasCentre()
        val r = 150f
        fun at(deg: Double) = c + Offset((r * cos(Math.toRadians(deg))).toFloat(), (r * sin(Math.toRadians(deg))).toFloat())
        preview.performTouchInput {
            down(0, at(180.0)); down(1, at(0.0))
            for (step in 1..10) {
                val a = step * 3.0
                updatePointerTo(0, at(180.0 + a)); updatePointerTo(1, at(a)); move()
            }
            up(0); up(1)
        }
        compose.waitForIdle()
        assertEquals(30.0, look.rotation, 1.0)
        vm.undo()
        compose.waitForIdle()
        assertEquals(0.0, look.rotation, 1e-9)
    }

    @Test fun everyClipSubLevelOpensWithABackArrow() {
        selectVideo()
        val levels = mapOf(
            "Transform" to "Advanced", "Stretch" to "Reset stretch", "Crop" to "Auto-crop", "Flip" to "Horizontal", "Opacity" to null,
            "Canvas" to "Blur", "Speed" to "Keep pitch", "Blend" to "Multiply", "Mask" to "Circle",
        )
        for ((name, inside) in levels) {
            tool(name)
            compose.onAllNodesWithContentDescription(TOOLBAR_BACK).assertCountEquals(1)
            if (inside != null) compose.onNode(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(inside)).performScrollTo()
            else compose.onNodeWithContentDescription("Opacity").assertExists()
            back() // to the clip tools, still selected
            assertEquals(setOf(videoId), vm.view.value.selection)
            assertEquals(null, vm.view.value.clipLevel)
        }
        back() // the clip tools' arrow deselects
        assertTrue(vm.view.value.selection.isEmpty())
    }

    @Test fun subLevelButtonsChangeTheLook() {
        selectVideo()
        tool("Transform"); tool("Rotate")
        assertEquals(90.0, look.rotation, 1e-9)
        back(); tool("Flip"); tool("Horizontal")
        assertTrue(look.flipH)
        back(); tool("Blend"); tool("Screen")
        assertEquals(com.vedit.core.model.visual.BlendMode.SCREEN, look.blend)
        back(); tool("Canvas"); tool("Fill")
        assertEquals(com.vedit.core.model.visual.FitMode.FILL, look.fit)
        // Four edits, four undo steps.
        repeat(4) { vm.undo() }
        compose.waitForIdle()
        assertEquals(ClipVisual.DEFAULT, look)
    }

    /** VID-12: a shape, Invert and None, each one undo step; the slider and values show only with a mask. */
    @Test fun maskLevelAddsInvertsAndRemovesAMask() {
        selectVideo()
        tool("Mask")
        compose.onAllNodes(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText("Feather")).assertCountEquals(0)
        tool("Circle")
        assertEquals(com.vedit.core.model.visual.ClipMask.default(com.vedit.core.model.visual.MaskShape.CIRCLE), look.mask)
        compose.onNode(hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText("Feather")).performScrollTo()
        compose.onNodeWithContentDescription("Mask Size").assertExists()
        tool("Invert")
        assertTrue(look.mask!!.invert)
        tool("Rectangle")
        assertEquals(com.vedit.core.model.visual.MaskShape.RECTANGLE, look.mask!!.shape)
        tool("Round")
        compose.onNodeWithContentDescription("Mask Round").assertExists()
        tool("None")
        assertEquals(null, look.mask)
        repeat(4) { vm.undo() }
        compose.waitForIdle()
        assertEquals(ClipVisual.DEFAULT, look)
    }

    @Test fun curveLevelAppliesEditsAndRemovesASpeedRamp() {
        selectVideo()
        tool("Speed")
        tool("Curve")
        assertEquals(ClipLevel.CURVE, vm.view.value.clipLevel)
        compose.onAllNodesWithContentDescription("Speed curve").assertCountEquals(0)
        val before = clip()
        tool("Montage")
        val ramped = clip()
        assertEquals(com.vedit.core.model.timeline.SpeedRamp.MONTAGE, ramped.speedCurve!!.ramp)
        assertEquals("the same source is shown", before.sourceOffsetAt(before.durationUs).toDouble(), ramped.sourceOffsetAt(ramped.durationUs).toDouble(), 100_000.0)
        compose.onNodeWithContentDescription("Speed curve").assertExists()
        compose.onNodeWithContentDescription("Point speed").assertExists()
        val points = ramped.speedCurve!!.points.size
        vm.updateView { it.copy(playheadUs = ramped.startUs + ramped.durationUs / 7) }
        compose.waitForIdle()
        tool("Add point")
        assertEquals(points + 1, clip().speedCurve!!.points.size)
        tool("None")
        assertEquals(null, clip().speedCurve)
        assertEquals(100, clip().speedPercent)
        back() // to Speed
        assertEquals(ClipLevel.SPEED, vm.view.value.clipLevel)
        repeat(3) { vm.undo() }
        compose.waitForIdle()
        assertEquals(before, clip())
    }

    @Test fun freezeInsertsAThreeSecondStill() {
        selectVideo()
        tool("Freeze")
        val stills = session.manifest.value.timeline.allClips().map { it.second }.filter { it.frozen }.toList()
        assertEquals(1, stills.size)
        assertTrue(kotlin.math.abs(stills.single().durationUs - 3_000_000L) < 40_000L)
    }
}
