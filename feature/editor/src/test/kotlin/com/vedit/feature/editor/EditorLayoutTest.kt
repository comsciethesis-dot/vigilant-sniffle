package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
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

/**
 * The portrait editor's layout at the phone's size (1208×2644 px ≈ 403×881 dp at 480 dpi):
 * preview size (about half the screen), the scrollable contextual bottom toolbar with in-place levels,
 * the Aspect ratio tool, and that every editor action is still reachable without pop-up sheets.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorLayoutTest {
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
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private val d get() = compose.density.density

    private fun label(node: SemanticsNode): String? =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }

    /** Labels of the bottom toolbar's actions. */
    private fun toolbar(): List<String> =
        compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes().mapNotNull(::label)

    /** Labels of everything that can be pressed on screen right now. */
    private fun clickable(): Set<String> = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull(::label).toSet()

    private fun press(text: String) { compose.onNodeWithText(text).performClick(); compose.waitForIdle() }
    private fun described(text: String) { compose.onNodeWithContentDescription(text).performClick(); compose.waitForIdle() }

    /** Labels of the toolbar's buttons, without a toggle's "On"/"Off". */
    private fun tools(): List<String> = toolbar().map { it.removeSuffix(" On").removeSuffix(" Off") }

    /** Buttons of the toolbar that are fully on screen (the row scrolls sideways). */
    private fun visibleTools(): Int {
        return compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes()
            .count { it.boundsInRoot.width >= it.size.width - 1 } // bounds are clipped to the visible part
    }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun canvasHeight(): Int = compose.onNode(hasContentDescription("Canvas", substring = true)).fetchSemanticsNode().size.height

    /** No pop-up sheet or dialog is open. */
    private fun assertNoPopup() = assertEquals(0, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size)

    /**
     * What is reachable from the main level in at most two taps: the main buttons, and every button of
     * each group they open (the back arrow returns one level each time).
     */
    private fun reachableFromMain(): Set<String> {
        val all = tools().toMutableSet()
        for (group in GROUPS) {
            tool(group)
            assertNoPopup()
            val inside = tools()
            assertEquals("$group opens a level with a back arrow", TOOLBAR_BACK, inside.first())
            all += inside
            described(TOOLBAR_BACK)
            assertEquals("back returns to the main level", MAIN, tools().filter { it != "Paste" })
        }
        return all
    }

    @Test fun previewIsAboutHalfTheScreenAndTheLargestElement() {
        val root = compose.onRoot().fetchSemanticsNode().size
        val preview = compose.onNode(hasContentDescription("Preview")).fetchSemanticsNode().size
        assertEquals(root.width, preview.width)
        assertTrue("preview ${preview.height} px of ${root.height} px", preview.height >= root.height * 0.45)
        val timeline = compose.onNode(hasContentDescription("Timeline,", substring = true)).fetchSemanticsNode().size
        assertTrue("preview ${preview.height} vs timeline ${timeline.height}", preview.height >= timeline.height)
        // At least three tracks show below the ruler (24 dp ruler, 48 dp rows).
        assertTrue("timeline ${timeline.height} px", timeline.height >= (24 + 3 * 48) * d)
        // A 16:9 canvas fills the width.
        assertEquals(root.width, compose.onNode(hasContentDescription("Canvas", substring = true)).fetchSemanticsNode().size.width)
        compose.capture("4-portrait-layout")

        // PRV-05: full screen shows only the preview; back to the editor with the exit button.
        described("Full screen")
        val full = compose.onNode(hasContentDescription("Preview")).fetchSemanticsNode().size
        assertEquals(root, full)
        assertEquals(0, compose.onAllNodes(hasContentDescription("Timeline,", substring = true)).fetchSemanticsNodes().size)
        described("Exit full screen")
        compose.onNode(hasContentDescription("Timeline,", substring = true)).assertExists()
    }

    /** UI-05 / PRJ-01: the Aspect ratio tool changes the canvas in place, 9:16 fills the preview's height, Undo restores it. */
    @Test fun aspectToolChangesTheCanvasAndIsUndoable() {
        val root = compose.onRoot().fetchSemanticsNode().size
        tool("Aspect ratio")
        assertEquals(listOf(TOOLBAR_BACK, "Original", "9:16", "16:9", "1:1", "4:5", "4:3", "21:9"), tools())
        tool("9:16")
        assertEquals(com.vedit.core.model.Resolution(1080, 1920), session.manifest.value.settings.resolution)
        compose.onNode(hasContentDescription("Canvas 1080×1920")).assertExists()
        assertTrue("9:16 canvas ${canvasHeight()} px of ${root.height} px", canvasHeight() >= root.height * 0.45)
        compose.capture("5-portrait-canvas")
        tool("1:1")
        assertEquals(com.vedit.core.model.Resolution(1080, 1080), session.manifest.value.settings.resolution)
        described("Undo"); described("Undo")
        assertEquals(com.vedit.core.model.Resolution(1920, 1080), session.manifest.value.settings.resolution)
        compose.onNode(hasContentDescription("Canvas 1920×1080")).assertExists()
        described("Redo")
        assertEquals(com.vedit.core.model.Resolution(1080, 1920), session.manifest.value.settings.resolution)
    }

    @Test fun bottomToolbarScrollsChangesLevelInPlaceAndHasLargeTargets() {
        // Nothing selected: the main level, one scrollable row with about six buttons in view.
        assertEquals(MAIN, tools())
        assertTrue("visible ${visibleTools()}", visibleTools() in 6..7) // about six on the GT 50 Pro
        val nodes = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes()
        for (n in nodes) assertTrue("${label(n)} is ${n.size}", n.size.width >= 48 * d - 1 && n.size.height >= 48 * d - 1)

        // A group opens its level in the same bar; back returns one level.
        tool("Playhead")
        assertEquals(listOf(TOOLBAR_BACK, "Previous edit", "Next edit", "Back one frame", "Forward one frame"), tools())
        assertNoPopup()
        tool("Forward one frame")
        described(TOOLBAR_BACK)
        assertEquals(MAIN, tools())

        // A linked video clip selected: the clip tools, with its sound tools (M4 Part A, effects from Part B) and Unlink; back deselects.
        val video = session.manifest.value.timeline.tracksOf(TrackKind.VIDEO).single().clips.first()
        vm.actions.select(video.id)
        compose.waitForIdle()
        assertEquals(listOf(TOOLBAR_BACK, "Split", "Delete", "Duplicate", "Style") + LOOK_BAR + listOf("Speed", "Freeze", "Reverse", "Scenes", "Stabilize", "Highlights", "Auto enhance", "Layer", "Blend", "Mask", "Replace", "Effects", "Filters", "Adjust", "Chroma key", "Volume", "Fade", "Channels", "Voice effects", "Audio effects", "Extract audio", "Beats", "Unlink", "Copy", "Ripple delete"), tools())
        described(TOOLBAR_BACK)
        assertTrue(vm.view.value.selection.isEmpty())
        assertEquals(MAIN, tools())

        // A photo selected: Duration instead of Unlink.
        val photo = session.manifest.value.timeline.tracksOf(TrackKind.VIDEO).single().clips.last()
        vm.actions.select(photo.id)
        compose.waitForIdle()
        assertEquals(listOf(TOOLBAR_BACK, "Split", "Delete", "Duplicate", "Style") + LOOK_BAR + listOf("Auto enhance", "Layer", "Blend", "Mask", "Replace", "Effects", "Filters", "Adjust", "Chroma key", "Duration", "Copy", "Ripple delete"), tools())

        // The control row: play/pause, time, undo, redo, full screen, and nothing else.
        for (c in listOf("Play", "Undo", "Redo", "Full screen")) compose.onNodeWithContentDescription(c).assertExists()
        // Play itself is not pressed here: Robolectric has no display, so it runs the playback loop's
        // per-refresh frame callbacks back to back and the test never goes idle. Playback is checked
        // on the phone (owner checklist).
    }

    @Test fun everythingFormerlyInMoreIsWithinTwoTapsWithoutPopups() {
        val t = session.manifest.value.timeline
        val video = t.tracksOf(TrackKind.VIDEO).single().clips.first()
        val photo = t.tracksOf(TrackKind.VIDEO).single().clips.last()
        val song = t.tracks.single { it.name == "Audio 2" }.clips.single()

        // Main level and its groups: at most two taps.
        val all = reachableFromMain().toMutableSet()
        // A clip's tools are one tap after selecting it (a tap on the clip).
        vm.actions.select(video.id); compose.waitForIdle(); all += tools()
        tool("Copy")
        vm.actions.select(photo.id); compose.waitForIdle(); all += tools()
        vm.updateView { it.copy(selection = setOf(photo.id, song.id)) }; compose.waitForIdle()
        all += tools() // two unlinked clips: Link; and Paste now that the clipboard has a clip
        vm.actions.clearSelection(); compose.waitForIdle()
        tool("In/Out"); tool("Set in"); all += tools(); described(TOOLBAR_BACK)
        vm.actions.selectMarker(t.markers.single().id); compose.waitForIdle()
        all += tools()
        vm.actions.clearSelection(); compose.waitForIdle()
        assertNoPopup()

        // Every action the More sheet had (Milestone 2 Part B), under its toolbar name now.
        val formerlyInMore = listOf(
            "Ripple delete", "Copy", "Paste", "Link", "Video track", "Audio track", "Add marker", "Name marker", "Delete marker",
            "Set in", "Set out", "Clear in/out", "Previous edit", "Next edit", "Back one frame", "Forward one frame",
            "Snapping", "Ripple mode", "Loop playback",
        )
        assertEquals(emptyList<String>(), formerlyInMore.filter { it !in all })
        // And the rest of the editor: clip tools, aspect ratios, track options, project menu, media, export.
        val elsewhere = mutableSetOf<String>()
        described("Video 1 options"); elsewhere += clickable(); press("Rename"); press("Cancel")
        described("Audio 1 options"); elsewhere += clickable(); press("Lock"); described("Audio 1 options"); press("Unlock")
        described("Audio 2 options"); elsewhere += clickable(); press("Rename"); press("Cancel") // the lower track: Move up
        described("Project menu"); elsewhere += clickable(); press("Project media, settings and backups")
        press("Add media"); elsewhere += clickable(); described("Close media")
        val rest = listOf(
            "Split", "Delete", "Duplicate", "Unlink", "Duration", "Split all", "Original", "9:16", "21:9",
            "Undo", "Redo", "Add media", "From gallery", "Export", "Rename", "Lock", "Hide", "Mute", "Move up", "Move down", "Delete track",
        )
        assertEquals(emptyList<String>(), rest.filter { it !in all + elsewhere })
    }

    private companion object {
        val MAIN = listOf("Add media", "Audio", "Overlay", "Colour clip", "Text", "Effects", "Filters", "Adjust", "Subtitles", "Add track", "Aspect ratio", "Split all", "Playhead", "Markers", "In/Out", "Edit options")
        /** The look sub-levels of a selected video or photo clip (M3 Part A). */
        val LOOK = listOf("Transform", "Stretch", "Crop", "Flip", "Opacity", "Canvas")
        /** The look tools as the clip bar lists them: Advanced (KF-11) right after Transform. */
        val LOOK_BAR = listOf("Transform", "Advanced") + LOOK.drop(1)
        val GROUPS = listOf("Audio", "Subtitles", "Add track", "Aspect ratio", "Playhead", "Markers", "In/Out", "Edit options")
    }
}
