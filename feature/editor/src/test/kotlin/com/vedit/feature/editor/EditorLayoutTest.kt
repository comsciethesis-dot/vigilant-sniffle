package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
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
 * preview size, the contextual bottom toolbar, and that every editor action is still reachable.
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

    /** What the toolbar and the More sheet offer in the current state. */
    private fun offered(): Set<String> {
        val onToolbar = toolbar().toSet()
        press("More")
        val inMore = clickable()
        described("Close More")
        return onToolbar + inMore
    }

    @Test fun previewIsFullWidthAndTheLargestElement() {
        val root = compose.onRoot().fetchSemanticsNode().size
        val preview = compose.onNode(hasContentDescription("Preview")).fetchSemanticsNode().size
        assertEquals(root.width, preview.width)
        assertTrue("preview ${preview.height} px of ${root.height} px", preview.height >= root.height * 0.35)
        val timeline = compose.onNode(hasContentDescription("Timeline,", substring = true)).fetchSemanticsNode().size
        assertTrue("preview ${preview.height} vs timeline ${timeline.height}", preview.height >= timeline.height)
        compose.capture("4-portrait-layout")

        // PRV-05: full screen shows only the preview; back to the editor with the exit button.
        described("Full screen")
        val full = compose.onNode(hasContentDescription("Preview")).fetchSemanticsNode().size
        assertEquals(root, full)
        assertEquals(0, compose.onAllNodes(hasContentDescription("Timeline,", substring = true)).fetchSemanticsNodes().size)
        described("Exit full screen")
        compose.onNode(hasContentDescription("Timeline,", substring = true)).assertExists()
    }

    @Test fun bottomToolbarIsContextualSmallAndHasLargeTargets() {
        // Nothing selected: Add media, Add audio, Add track and More.
        assertEquals(listOf("Add media", "Add audio", "Add track", "More"), toolbar())
        val nodes = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes()
        assertTrue(nodes.size <= 6)
        for (n in nodes) assertTrue("${label(n)} is ${n.size}", n.size.width >= 48 * d - 1 && n.size.height >= 48 * d - 1)

        // A linked video clip selected: the clip tools, with Unlink.
        val video = session.manifest.value.timeline.tracksOf(TrackKind.VIDEO).single().clips.first()
        vm.actions.select(video.id)
        compose.waitForIdle()
        assertEquals(listOf("Split", "Delete", "Duplicate", "Unlink", "More"), toolbar())

        // A photo selected: Duration instead of Unlink.
        val photo = session.manifest.value.timeline.tracksOf(TrackKind.VIDEO).single().clips.last()
        vm.actions.select(photo.id)
        compose.waitForIdle()
        assertEquals(listOf("Split", "Delete", "Duplicate", "Duration", "More"), toolbar())

        // The control row: play/pause, time, undo, redo, full screen, and nothing else.
        for (c in listOf("Play", "Undo", "Redo", "Full screen")) compose.onNodeWithContentDescription(c).assertExists()
        // Play itself is not pressed here: Robolectric has no display, so it runs the playback loop's
        // per-refresh frame callbacks back to back and the test never goes idle. Playback is checked
        // on the phone (owner checklist).
    }

    @Test fun everyEditorActionIsReachableAndNothingExports() {
        val all = mutableSetOf<String>()
        val t = session.manifest.value.timeline
        val video = t.tracksOf(TrackKind.VIDEO).single().clips.first()
        val photo = t.tracksOf(TrackKind.VIDEO).single().clips.last()
        val song = t.tracks.single { it.name == "Audio 2" }.clips.single()

        all += offered() // nothing selected
        press("Add track"); all += clickable(); press("Video track")
        described("Video 1 options"); all += clickable(); press("Rename"); press("Cancel")
        described("Audio 1 options"); all += clickable(); press("Lock"); described("Audio 1 options"); press("Unlock")
        described("Project menu"); all += clickable(); press("Project media, settings and backups")

        vm.actions.select(video.id); compose.waitForIdle()
        all += offered()
        press("More"); press("Copy")
        vm.actions.select(photo.id); compose.waitForIdle()
        all += offered() // a photo: Duration
        vm.updateView { it.copy(selection = setOf(photo.id, song.id)) }; compose.waitForIdle()
        all += offered() // two unlinked clips: Link; and Paste now that the clipboard has a clip
        vm.actions.clearSelection(); press("More"); press("Set in")
        vm.actions.selectMarker(t.markers.single().id); compose.waitForIdle()
        all += offered()

        val previous = listOf(
            "Split", "Delete", "Ripple delete", "Duplicate", "Copy", "Paste", "Unlink", "Link", "Duration",
            "Add video track", "Add audio track", "Add marker at the playhead", "Name marker", "Delete marker",
            "Set in", "Set out", "Clear in/out", "Previous edit", "Next edit", "Back one frame", "Forward one frame",
            "Magnetic snapping", "Ripple editing", "Undo", "Redo", "Add media", "Import",
            "Rename", "Lock", "Hide", "Mute", "Move up", "Move down", "Delete track", "Project media, settings and backups",
        )
        vm.actions.clearSelection(); compose.waitForIdle()
        press("Add media"); all += clickable(); described("Close media")
        assertEquals(emptyList<String>(), previous.filter { it !in all })
        assertTrue("nothing exports yet: $all", all.none { it.contains("export", ignoreCase = true) })
    }
}
