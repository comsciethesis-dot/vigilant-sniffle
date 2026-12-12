package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.A11yAudit
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * UI-09: the accessibility audit ([A11yAudit]: names for TalkBack, 48 dp touch targets, no text cut off)
 * over the editor at the GT 50 Pro's size: the main level and every group, the clip tools of a video, a
 * photo and a song with each panel they open in place, the text sheet's tabs, the media and export
 * sheets, the project menu and a track menu. [EditorAccessibilityLargeFontTest] runs it at 200% font size.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
open class EditorAccessibilityTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private val problems = linkedSetOf<String>()

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        val project = try { graph.sampleProject() } catch (e: IllegalStateException) {
            // Diagnostic: after the 200% text sheet run, later tests have stalled here with every background
            // thread taken. Name the threads that are not idle.
            val dump = Thread.getAllStackTraces().filter { (t, st) ->
                (t.name.contains("DefaultDispatcher") || t.name.contains("arch_disk_io")) && st.none { it.methodName == "park" && it.className.contains("CoroutineScheduler") }
            }.entries.joinToString("\n") { (t, st) -> "${t.name} ${t.state}\n  " + st.take(40).joinToString("\n  ") }
            // And whoever holds the locks those threads wait for, with its stack.
            val mx = java.lang.management.ManagementFactory.getThreadMXBean()
            val owners = mx.dumpAllThreads(true, true).filter { it.lockOwnerId >= 0 }.map { it.lockOwnerId }.toSet()
            val ownerDump = mx.dumpAllThreads(true, true).filter { it.threadId in owners }.joinToString("\n") { i ->
                "LOCK OWNER ${i.threadName} ${i.threadState}\n  " + i.stackTrace.take(60).joinToString("\n  ")
            }
            throw IllegalStateException("sampleProject stalled; lock owners:\n$ownerDump\nbusy threads:\n$dump", e)
        }
        vm = graph.viewModel(project)
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
    }

    @After fun tearDown() {
        graph.close()
        // Diagnostic: after the 200% run, every later editor test once stalled creating its project, as if the
        // background threads were all taken. Any thread still in app code a second after closing is reported.
        Thread.sleep(1000)
        val busy = Thread.getAllStackTraces().filter { (t, st) ->
            t != Thread.currentThread() && !t.name.contains("Main", ignoreCase = true) && st.take(12).any { it.className.startsWith("com.vedit") }
        }
        check(busy.isEmpty()) {
            "threads still busy in app code after the test:\n" + busy.entries.joinToString("\n") { (t, st) -> "${t.name} ${t.state}\n  " + st.take(30).joinToString("\n  ") }
        }
    }

    /** Audits the screen (and any dialog or menu over it) and keeps what it finds under [where]. */
    private fun audit(where: String) {
        compose.waitForIdle()
        for (root in compose.onAllNodes(isRoot()).fetchSemanticsNodes()) A11yAudit.problems(root, compose.density).forEach { problems += "$where — $it" }
    }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun press(text: String) { compose.onNodeWithText(text).performClick(); compose.waitForIdle() }
    private fun described(text: String) { compose.onNodeWithContentDescription(text).performClick(); compose.waitForIdle() }

    /** Back to the main level with nothing selected and no panel open. */
    private fun reset() {
        vm.actions.clearSelection()
        vm.updateView { EditorView(playheadUs = it.playheadUs, dpPerSecond = it.dpPerSecond) }
        compose.waitForIdle()
    }

    private fun clip(kind: ClipKind) = session.manifest.value.timeline.allClips().map { it.second }.first { it.kind == kind }

    /** Selects [clipId], audits its tools, then opens each of [levels] in turn (each from a fresh selection). */
    private fun clipTools(name: String, clipId: String, levels: List<String>) {
        reset(); vm.actions.select(clipId); audit("$name tools")
        for (level in levels) {
            reset(); vm.actions.select(clipId); compose.waitForIdle()
            tool(level); audit("$name › $level")
        }
    }

    private fun assertNoProblems() =
        assertEquals("accessibility problems:\n" + problems.joinToString("\n"), emptyList<String>(), problems.toList())

    @Test fun mainLevelAndGroups() {
        audit("main level")
        for (group in GROUPS) { tool(group); audit(group); described(TOOLBAR_BACK) }
        tool(EFFECTS_TOOL); audit("Effects (browse)"); reset()
        assertNoProblems()
    }

    @Test fun videoClipTools() {
        clipTools("video", clip(ClipKind.VIDEO).id, LOOK + listOf("Speed", "Layer", "Blend", "Mask", "Volume", "Fade", "Channels", "Voice effects", "Audio effects"))
        reset(); assertNoProblems()
    }

    @Test fun photoSongAndMarkerTools() {
        clipTools("photo", clip(ClipKind.IMAGE).id, LOOK + listOf("Effects", "Filters", "Adjust", "Chroma key"))
        val song = session.manifest.value.timeline.tracks.single { it.kind == TrackKind.AUDIO && it.name == "Audio 2" }.clips.single()
        clipTools("song", song.id, emptyList())
        reset(); vm.actions.selectMarker(session.manifest.value.timeline.markers.single().id); audit("marker tools")
        reset(); assertNoProblems()
    }

    @Test fun textSheetTabs() {
        vm.text.addText(); compose.waitForIdle()
        for (tab in TextTab.entries) { vm.text.openTab(tab); audit("text sheet › ${tab.label}") }
        reset(); assertNoProblems()
    }

    @Test fun menusAndSheets() {
        described("Project menu"); audit("project menu"); press("Project media, settings and backups")
        described("Video 1 options"); audit("track menu"); press("Rename"); audit("rename dialog"); press("Cancel")
        tool("Add media"); audit("media sheet"); described("Close media")
        compose.onNode(hasText("Export") and hasClickAction()).performClick(); compose.waitForIdle()
        // As EditorExportPartBTest: the sheet's setup must finish before the project is closed.
        waitFor { vm.export.setup.value != null && vm.export.choices.value != null }
        audit("export sheet")
        described("Close export")
        assertNoProblems()
    }

    private companion object {
        val GROUPS = listOf("Audio", "Subtitles", "Add track", "Aspect ratio", "Playhead", "Markers", "In/Out", "Edit options")
        val LOOK = listOf("Transform", "Stretch", "Crop", "Flip", "Opacity", "Canvas")
    }
}

/** UI-09: the same audit at the largest font size Android offers (200%). */
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi", fontScale = 2f)
class EditorAccessibilityLargeFontTest : EditorAccessibilityTest()
