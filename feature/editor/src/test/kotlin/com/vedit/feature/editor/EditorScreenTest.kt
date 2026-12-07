package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.TrackKind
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
import kotlin.math.abs

/**
 * The real portrait editor screen on Robolectric at the phone's size (1208×2644 px at an assumed
 * 480 dpi: 403×881 dp): real touches on the timeline go through the gesture code into the model's edits and the
 * project session. Screenshots are written to `build/outputs/editor-ui/` for inspection.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
    }
    @After fun tearDown() = graph.close()

    @Test fun touchEditsGoThroughTheModelAndAreUndoable() {
        val vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        // DEV-04: the codec check runs before anything is decoded; this file is not a real video, and the
        // preview says so instead of showing something else.
        waitFor { vm.previewNotices.value.any { "clip.mp4" in it } }
        compose.onNodeWithText("Can't show \"clip.mp4\"", substring = true).assertExists()
        compose.waitForIdle()
        compose.capture("1-opened")
        val session = (vm.load.value as EditorLoad.Ready).session
        val fm = FrameMath(session.manifest.value.settings.frameRate)
        val start = session.manifest.value.timeline
        val video = start.tracksOf(TrackKind.VIDEO).single().clips.first()
        val sound = start.withLinked(listOf(video.id)).single { it != video.id }
        assertEquals(setOf("s1"), vm.missing.value.keys)

        // Zoomed so that 0–10 s fits right of the centred playhead.
        vm.setZoom(15.0)
        val timeline = compose.onNode(hasContentDescription("Timeline,", substring = true))
        val width = timeline.fetchSemanticsNode().size.width.toFloat()
        val d = compose.density.density
        fun x(us: Long): Float = width / 2 + ((us - vm.view.value.playheadUs) / 1e6 * vm.view.value.dpPerSecond * d).toFloat()
        val videoRow = 60 * d // ruler 32 dp + half of the 56 dp video row

        // TL-16: a tap selects the clip; its linked sound is part of the selection, and the bottom
        // toolbar switches to the clip tools.
        timeline.performTouchInput { click(Offset(x(2_000_000), videoRow)) }
        compose.waitForIdle()
        assertEquals(setOf(video.id), vm.view.value.selection)
        compose.onNodeWithText("Unlink").assertExists()
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("1 selected (+1 linked)").assertExists()
        compose.onNodeWithContentDescription("Close More").performClick()
        compose.waitForIdle()

        // TL-09 + TL-25: dragging the selected clip moves it and its sound by the same frames.
        vm.updateView { it.copy(snapping = false) }
        timeline.performTouchInput { swipe(Offset(x(2_000_000), videoRow), Offset(x(4_000_000), videoRow), 400) }
        compose.waitForIdle()
        var t = session.manifest.value.timeline
        assertEquals(2_000_000L to 10_000_000L, t.clip(video.id)!!.let { it.startUs to it.endUs })
        assertEquals(2_000_000L, t.clip(sound)!!.startUs)

        // TL-11: dragging the tail handle trims both (30 dp: the drag must pass Robolectric's touch slop); the photo right after it is not selected, the handle wins.
        timeline.performTouchInput { swipe(Offset(x(10_000_000) - 4 * d, videoRow), Offset(x(8_000_000) - 4 * d, videoRow), 400) }
        compose.waitForIdle()
        t = session.manifest.value.timeline
        assertEquals(8_000_000L, t.clip(video.id)!!.endUs)
        assertEquals(8_000_000L, t.clip(sound)!!.endUs)

        // TL-18: a tap on the ruler moves the playhead there, onto a frame start (2 s from the "Chorus"
        // marker, so the tap doesn't select it).
        timeline.performTouchInput { click(Offset(x(4_000_000), 16 * d)) }
        compose.waitForIdle()
        val playhead = vm.view.value.playheadUs
        assertTrue("playhead $playhead", abs(playhead - 4_000_000) <= 34_000 && fm.isBoundary(playhead))

        // TL-10 + TL-23: split from the toolbar, undo, redo.
        val clips = t.clipCount
        compose.onNodeWithText("Split").performClick()
        compose.waitForIdle()
        assertEquals(clips + 2, session.manifest.value.timeline.clipCount)
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.waitForIdle()
        assertEquals(t, session.manifest.value.timeline)
        compose.onNodeWithContentDescription("Redo").performClick()
        compose.waitForIdle()
        assertEquals(clips + 2, session.manifest.value.timeline.clipCount)

        // TL-16: long-press adds the photo to the selection.
        val photo = session.manifest.value.timeline.tracksOf(TrackKind.VIDEO).single().clips.last()
        timeline.performTouchInput { longClick(Offset(x(10_500_000), videoRow)) }
        compose.waitForIdle()
        assertTrue(photo.id in vm.view.value.selection)

        // TL-17: pinching out zooms in.
        val zoom = vm.view.value.dpPerSecond
        timeline.performTouchInput {
            val c = Offset(width / 2, 120 * d)
            pinch(c - Offset(40 * d, 0f), c - Offset(160 * d, 0f), c + Offset(40 * d, 0f), c + Offset(160 * d, 0f), 300)
        }
        compose.waitForIdle()
        assertTrue("zoom ${vm.view.value.dpPerSecond} after $zoom", vm.view.value.dpPerSecond > zoom * 2)

        // TL-04: a locked track refuses edits with a visible reason.
        compose.onNodeWithContentDescription("Audio 1 options").performClick()
        compose.onNodeWithText("Lock").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Delete").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        val refusal = vm.message.value
        assertTrue("$refusal", refusal!!.error && refusal.text.contains("\"Audio 1\" is locked"))
        compose.onNodeWithText("Track \"Audio 1\" is locked. Unlock it to edit its clips.").assertExists()
        compose.capture("2-after-edits")
        compose.mainClock.autoAdvance = true
    }

    @Test fun editorTabExplainsWhenThereIsNoProjectAndResumesTheLastOne() {
        val none = graph.viewModel(null)
        waitFor { none.load.value is EditorLoad.NoProject }

        val first = graph.sampleProject("First")
        val second = graph.sampleProject("Second")
        val opened = graph.viewModel(first)
        waitFor { opened.load.value is EditorLoad.Ready }
        graph.offMain { graph.manager.close() }

        // UI-06: with no project named, the editor resumes the one opened last, not the newest.
        val resumed = graph.viewModel(null)
        waitFor { resumed.load.value is EditorLoad.Ready }
        assertEquals(first, (resumed.load.value as EditorLoad.Ready).session.id)
        assertTrue(second != first)

        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, none) } }
        compose.onNodeWithText("No project to edit").assertExists()
        compose.onNodeWithText("Go to Projects").assertExists()
    }
}
