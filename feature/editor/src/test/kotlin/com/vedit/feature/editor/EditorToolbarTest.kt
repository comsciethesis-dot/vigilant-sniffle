package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
 * The editor's bottom toolbar, More sheet, track menus and dialogs on Robolectric at the phone's portrait
 * size: each control is pressed the way the owner would, and the result is read back from the open
 * project's timeline.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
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
        vm.setZoom(15.0) // 0.8 s per 12 dp snapping distance; about ±11 s of timeline on screen
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val timeline: Timeline get() = session.manifest.value.timeline
    private val fm get() = FrameMath(session.manifest.value.settings.frameRate)
    private val canvas get() = compose.onNode(hasContentDescription("Timeline,", substring = true))
    private val d get() = compose.density.density
    private val videoRow get() = 48 * d // ruler 24 dp + half of the 48 dp row of "Video 1"

    private fun x(us: Long): Float {
        val width = canvas.fetchSemanticsNode().size.width.toFloat()
        return width / 2 + ((us - vm.view.value.playheadUs) / 1e6 * vm.view.value.dpPerSecond * d).toFloat()
    }

    private fun rulerTap(us: Long) = tapAt(x(us), 12 * d)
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

    /** A button on the bottom toolbar (scrolled into view). */
    private fun tool(text: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(text)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** Back to the toolbar's main level (this also clears a selection). */
    private fun toMain() {
        while (compose.onAllNodesWithContentDescription(TOOLBAR_BACK).fetchSemanticsNodes().isNotEmpty()) described(TOOLBAR_BACK)
    }

    /** Opens a group of the main level, presses its buttons (the bar stays on that level) and goes back. */
    private fun group(name: String, vararg items: String) {
        toMain()
        tool(name)
        for (item in items) tool(item)
        described(TOOLBAR_BACK)
    }

    private fun trackMenu(track: String, item: String) {
        described("$track options")
        press(item)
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
        group("Add track", "Video track")
        assertEquals(listOf("Video 2", "Video 1"), videoNames())
        trackMenu("Video 2", "Rename")
        compose.onNode(hasSetTextAction()).performTextReplacement("B-roll")
        press("Rename")
        assertEquals(listOf("B-roll", "Video 1"), videoNames())
        trackMenu("B-roll", "Move down")
        assertEquals(listOf("Video 1", "B-roll"), videoNames())
        trackMenu("B-roll", "Delete track")
        assertEquals(listOf("Video 1"), videoNames())

        // TL-21: add a marker at the playhead and name it; a tap on a marker selects it; delete it.
        rulerTap(3_000_000)
        toMain(); tool("Markers"); tool("Add marker") // the new marker is selected: the bar shows its tools
        val added = timeline.markers.single { it.id != chorus.id }
        assertTrue(abs(added.timeUs - 3_000_000) <= 34_000 && fm.isBoundary(added.timeUs))
        assertEquals(added.id, vm.view.value.selectedMarkerId)
        tool("Name marker")
        compose.onNode(hasSetTextAction()).performTextReplacement("Intro")
        press("Save")
        assertEquals("Intro", timeline.markers.single { it.id == added.id }.label)
        rulerTap(chorus.timeUs)
        assertEquals(chorus.id, vm.view.value.selectedMarkerId)
        rulerTap(added.timeUs)
        tool("Delete marker")
        assertEquals(listOf(chorus.id), timeline.markers.map { it.id })

        // TL-22: in and out points at the playhead, then cleared.
        rulerTap(2_000_000); group("In/Out", "Set in")
        rulerTap(4_000_000); group("In/Out", "Set out")
        assertTrue("in ${timeline.inUs}", abs(timeline.inUs!! - 2_000_000) <= 34_000)
        assertEquals(vm.view.value.playheadUs, timeline.outUs)
        group("In/Out", "Clear in/out")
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

        // TL-08: with nothing selected, Add media opens the media grid; a tap adds the video at the
        // playhead with its sound, linked, and closes the grid.
        tapVideo(9_000_000) // empty part of the track: clears the selection
        rulerTap(9_000_000)
        val at = vm.view.value.playheadUs
        tool("Add media")
        compose.onNodeWithContentDescription("Close media").assertExists()
        described("Add clip.mp4 at the playhead")
        compose.onAllNodesWithContentDescription("Close media").assertCountEquals(0)
        val video = timeline.tracksOf(TrackKind.VIDEO).single().clips.single { it.startUs == at && it.mediaId == "v1" }
        val sound = timeline.withLinked(listOf(video.id)).single { it != video.id }
        assertEquals(at, clip(sound).startUs)
        assertEquals("Audio 1", timeline.tracks.single { t -> t.clips.any { it.id == sound } }.name)

        // TL-20 + TL-25: a ripple trim of the photo pushes the later video and its linked sound (on a
        // track the trim does not touch) by the same two seconds (30 dp: past Robolectric's touch slop).
        group("Edit options", "Snapping", "Ripple mode") // snapping off, so the drag lands exactly; ripple on
        tapVideo(3_000_000)
        drag(4_500_000, 6_500_000, offset = -4 * d) // the tail handle
        assertEquals(6_500_000L, clip(photo.id).endUs)
        assertEquals(at + 2_000_000, clip(video.id).startUs)
        assertEquals(at + 2_000_000, clip(sound).startUs)
        group("Edit options", "Ripple mode", "Snapping") // ripple off, snapping on (going back to the main level deselects)
        tapVideo(3_500_000) // select the photo again

        // TL-19: with snapping on, a clip dropped 0.08 s before the "Chorus" marker lands on it.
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
        rulerTap(13_000_000) // room to scroll: the playhead stops at the end of the timeline (20 s)
        val before = vm.view.value.playheadUs
        canvas.performTouchInput { swipe(Offset(width * 0.75f, 12 * d), Offset(width * 0.75f - 90 * d, 12 * d), 600) }
        compose.waitForIdle()
        val scrolled = vm.view.value.playheadUs
        assertTrue("playhead $before -> $scrolled", scrolled >= before + 2_900_000 && fm.isBoundary(scrolled))
        group("Playhead", "Forward one frame")
        assertEquals(fm.timeOf(fm.frameOf(scrolled) + 1), vm.view.value.playheadUs)
        group("Playhead", "Back one frame", "Back one frame")
        assertEquals(fm.timeOf(fm.frameOf(scrolled) - 1), vm.view.value.playheadUs)

        // TL-04: hide and mute are stored on the tracks.
        trackMenu("Video 1", "Hide")
        trackMenu("Audio 1", "Mute")
        assertTrue(timeline.tracks.single { it.name == "Video 1" }.hidden)
        assertTrue(timeline.tracks.single { it.name == "Audio 1" }.muted)
        // Layers show their place (1 = front) before their state (M3 Part B2).
        compose.onNodeWithContentDescription("Video 1 options").assert(SemanticsMatcher("a hidden layer") { n ->
            n.config.getOrNull(SemanticsProperties.StateDescription).orEmpty().let { it.startsWith("layer ") && it.endsWith(", hidden") }
        })
        compose.onNodeWithContentDescription("Audio 1 options").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "muted"))
        compose.capture("3-toolbar-edits")
    }
}
