package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.FrameMath
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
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
 * The editor's buttons, menus and dialogs on Robolectric at the phone's landscape size: each control is
 * pressed the way the owner would, and the result is read back from the open project's timeline.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w881dp-h403dp-land-xxhdpi")
class EditorToolbarTest {
    @get:Rule val compose = createComposeRule()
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
        vm.setZoom(30.0) // 0.4 s per 12 dp snapping distance; about ±11 s of timeline on screen
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private val fm get() = FrameMath(session.manifest.value.settings.frameRate)
    private val canvas get() = compose.onNode(hasContentDescription("Timeline,", substring = true))
    private val d get() = compose.density.density
    private val videoRow get() = 60 * d // ruler 32 dp + half of the 56 dp row of "Video 1"

    private fun x(us: Long): Float {
        val width = canvas.fetchSemanticsNode().size.width.toFloat()
        return width / 2 + ((us - vm.view.value.playheadUs) / 1e6 * vm.view.value.dpPerSecond * d).toFloat()
    }

    private fun rulerTap(us: Long) = tapAt(x(us), 16 * d)
    private fun tapVideo(us: Long) = tapAt(x(us), videoRow)
    private fun tapAt(px: Float, py: Float) {
        canvas.performTouchInput { click(Offset(px, py)) }
        compose.waitForIdle()
    }

    private fun drag(fromUs: Long, toUs: Long, offset: Float = 0f) {
        val from = x(fromUs) + offset
        val to = x(toUs) + offset
        canvas.performTouchInput { swipe(Offset(from, videoRow), Offset(to, videoRow), 400) }
        compose.waitForIdle()
    }

    /** A button, menu item or dialog button. */
    private fun press(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    /** A button in the selection toolbar, which scrolls sideways. */
    private fun tool(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun described(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        compose.waitForIdle()
    }

    private fun clip(id: String): Clip = checkNotNull(timeline.clip(id)) { "clip $id is gone" }
    private fun videoNames() = timeline.tracksOf(TrackKind.VIDEO).map { it.name }

    @Test fun toolbarMenusAndDialogsEditTheTimeline() {
        val original = timeline.tracksOf(TrackKind.VIDEO).single().clips.first() // clip.mp4, 0–8 s, with its sound
        val photo = timeline.tracksOf(TrackKind.VIDEO).single().clips.last() // 10–15 s
        val song = timeline.tracks.single { it.name == "Audio 2" }.clips.single() // missing file, 0–20 s
        val chorus = timeline.markers.single()

        // TL-03: add a video track (it goes on top), rename it, move it down, delete it.
        described("Add video track")
        assertEquals(listOf("Video 2", "Video 1"), videoNames())
        press("Video 2"); press("Rename")
        compose.onNode(hasSetTextAction()).performTextReplacement("B-roll")
        press("Rename")
        assertEquals(listOf("B-roll", "Video 1"), videoNames())
        press("B-roll"); press("Move down")
        assertEquals(listOf("Video 1", "B-roll"), videoNames())
        press("B-roll"); press("Delete track")
        assertEquals(listOf("Video 1"), videoNames())

        // TL-21: add a marker at the playhead and name it; a tap on a marker selects it; delete it.
        rulerTap(3_000_000)
        described("Add marker at the playhead")
        val added = timeline.markers.single { it.id != chorus.id }
        assertTrue(abs(added.timeUs - 3_000_000) <= 34_000 && fm.isBoundary(added.timeUs))
        compose.onNodeWithText("Marker at ${fm.timecode(added.timeUs)}").assertExists()
        tool("Name marker")
        compose.onNode(hasSetTextAction()).performTextReplacement("Intro")
        press("Save")
        assertEquals("Intro", timeline.markers.single { it.id == added.id }.label)
        rulerTap(chorus.timeUs)
        assertEquals(chorus.id, vm.view.value.selectedMarkerId)
        compose.onNodeWithText("Marker at 0:00:06:00 · Chorus").assertExists()
        rulerTap(added.timeUs)
        tool("Delete marker")
        assertEquals(listOf(chorus.id), timeline.markers.map { it.id })

        // TL-22: in and out points at the playhead, then cleared.
        rulerTap(2_000_000); tool("Set in")
        rulerTap(4_000_000); tool("Set out")
        assertTrue("in ${timeline.inUs}", abs(timeline.inUs!! - 2_000_000) <= 34_000)
        assertEquals(vm.view.value.playheadUs, timeline.outUs)
        tool("Clear in/out")
        assertNull(timeline.inUs)
        assertNull(timeline.outUs)

        // TL-13: duplicate goes right after the clip (here onto a new track, the photo is in the way); undo.
        val count = timeline.clipCount
        tapVideo(1_000_000)
        assertEquals(setOf(original.id), vm.view.value.selection)
        tool("Duplicate")
        assertEquals(count + 2, timeline.clipCount)
        described("Undo")
        assertEquals(count, timeline.clipCount)

        // TL-12: ripple delete removes the clip and its sound; the photo closes the gap; the song stays.
        tapVideo(1_000_000)
        tool("Ripple delete")
        assertNull(timeline.clip(original.id))
        assertEquals(2_000_000L to 7_000_000L, clip(photo.id).let { it.startUs to it.endUs })
        assertEquals(song, clip(song.id))

        // VID-01: the photo's duration from the dialog.
        tapVideo(3_000_000)
        tool("Duration")
        compose.onNode(hasSetTextAction()).performTextReplacement("2.5")
        press("Set")
        assertEquals(4_500_000L, clip(photo.id).endUs)

        // TL-08: the media panel adds the video at the playhead with its sound, linked.
        rulerTap(9_000_000)
        val at = vm.view.value.playheadUs
        described("Add clip.mp4 at the playhead")
        val video = timeline.tracksOf(TrackKind.VIDEO).single().clips.single { it.startUs == at && it.mediaId == "v1" }
        val sound = timeline.withLinked(listOf(video.id)).single { it != video.id }
        assertEquals(at, clip(sound).startUs)
        assertEquals("Audio 1", timeline.tracks.single { t -> t.clips.any { it.id == sound } }.name)

        // TL-20 + TL-25: a ripple trim of the photo pushes the later video and its linked sound (on a
        // track the trim does not touch) by the same second.
        described("Magnetic snapping") // off, so the drag lands exactly
        described("Ripple editing") // on
        tapVideo(3_000_000)
        drag(4_500_000, 5_500_000, offset = -4 * d) // the tail handle
        assertEquals(5_500_000L, clip(photo.id).endUs)
        assertEquals(at + 1_000_000, clip(video.id).startUs)
        assertEquals(at + 1_000_000, clip(sound).startUs)
        described("Ripple editing") // off

        // TL-19: with snapping on, a clip dropped 0.08 s before the "Chorus" marker lands on it.
        described("Magnetic snapping") // on
        drag(3_500_000, 3_500_000 + 3_920_000)
        assertEquals(chorus.timeUs, clip(photo.id).startUs)

        // TL-13 + TL-12: copy, paste at the playhead on the photo's own track, delete the copy.
        tapVideo(7_000_000)
        tool("Copy")
        assertEquals(EditorMessage("Copied 1 clip. Paste puts it at the playhead.", error = false), vm.message.value)
        rulerTap(13_000_000); rulerTap(19_000_000)
        tool("Paste")
        val copy = vm.view.value.selection.single()
        assertEquals(clip(photo.id).durationUs, clip(copy).durationUs)
        assertEquals("Video 1", timeline.tracks.single { t -> t.clips.any { it.id == copy } }.name)
        tool("Delete")
        assertNull(timeline.clip(copy))

        // TL-17 + TL-18: dragging the ruler scrolls the timeline under the fixed playhead (with a fling),
        // and the playhead settles on a frame; the frame buttons step exactly one frame.
        val before = vm.view.value.playheadUs
        canvas.performTouchInput { swipe(Offset(width * 0.75f, 16 * d), Offset(width * 0.75f - 90 * d, 16 * d), 600) }
        compose.waitForIdle()
        val scrolled = vm.view.value.playheadUs
        assertTrue("playhead $before -> $scrolled", scrolled >= before + 2_900_000 && fm.isBoundary(scrolled))
        described("Forward one frame")
        assertEquals(fm.timeOf(fm.frameOf(scrolled) + 1), vm.view.value.playheadUs)
        described("Back one frame"); described("Back one frame")
        assertEquals(fm.timeOf(fm.frameOf(scrolled) - 1), vm.view.value.playheadUs)

        // TL-04: hide and mute are stored on the tracks.
        described("Hide Video 1")
        described("Mute Audio 1")
        assertTrue(timeline.tracks.single { it.name == "Video 1" }.hidden)
        assertTrue(timeline.tracks.single { it.name == "Audio 1" }.muted)
        compose.onNodeWithContentDescription("Show Video 1").assertExists()
        compose.onNodeWithContentDescription("Unmute Audio 1").assertExists()
        compose.capture("3-toolbar-edits")
    }
}
