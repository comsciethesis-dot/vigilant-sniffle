package com.vedit.feature.editor

import android.content.Context
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Milestone 3 Part B in the editor at the GT 50 Pro's size (1208×2644 px): text clips and their panel,
 * tap-to-select on the preview, toolbar labels that are never cut short, the relink banner, and SRT
 * and font import through the editor's own commands.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorTextTest {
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

    private val timeline: Timeline get() = session.manifest.value.timeline

    private fun tools(): List<String> = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG))).fetchSemanticsNodes().mapNotNull { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
    }.map { it.removeSuffix(" On").removeSuffix(" Off") }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun back() { compose.onNodeWithContentDescription(TOOLBAR_BACK).performClick(); compose.waitForIdle() }
    private fun done() { compose.onNodeWithContentDescription(TEXT_DONE).performClick(); compose.waitForIdle() }

    private fun textClip() = timeline.allClips().map { it.second }.single { it.kind == ClipKind.TEXT }

    /** Removes the offline song so its banner doesn't matter to the test. */
    private fun dropOfflineSong() {
        val song = timeline.allClips().map { it.second }.single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> com.vedit.core.model.timeline.ClipEdits.delete(t, setOf(song)) })
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
    }

    /** Where a canvas point (0..1) is on screen, relative to the preview. */
    private fun onCanvas(fx: Float, fy: Float): Offset {
        val canvas = compose.onNode(hasContentDescription("Canvas ", substring = true)).fetchSemanticsNode().boundsInRoot
        val preview = compose.onNode(hasContentDescription("Preview")).fetchSemanticsNode().boundsInRoot
        return Offset(canvas.left + canvas.width * fx, canvas.top + canvas.height * fy) - preview.topLeft
    }

    private fun tapPreview(fx: Float, fy: Float) {
        val at = onCanvas(fx, fy)
        compose.onNode(hasContentDescription("Preview")).performTouchInput { click(at) }
        compose.waitForIdle()
    }

    @Test fun textButtonAddsCentredTextOnATextTrackAndOpensTheTextField() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool("Text")
        val clip = textClip()
        assertEquals(TrackKind.TEXT, timeline.trackOf(clip.id)!!.kind)
        assertEquals(timeline.tracks.first().id, timeline.trackOf(clip.id)!!.id) // above the video tracks
        assertEquals(2_000_000, clip.startUs)
        assertEquals(3_000_000, clip.endUs - clip.startUs)
        assertEquals(setOf(clip.id), vm.view.value.selection)
        assertEquals(ClipLevel.TEXT_EDIT, vm.view.value.clipLevel)
        compose.onNodeWithContentDescription(TEXT_INPUT_DESCRIPTION).performTextReplacement("Hello 🎉")
        // Typing shows in the preview at once but is one undo step, recorded with the check mark.
        assertEquals("Text", textClip().text)
        done()
        assertEquals("Hello 🎉", textClip().text)
        assertEquals(null, vm.view.value.clipLevel)
        // One undo removes the typing, another the clip.
        vm.undo(); compose.waitForIdle()
        assertEquals("Text", textClip().text)
    }

    @Test fun lastingTextShowsTheTextForTheWholeVideoAndTurnsOff() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool("Text"); done()
        val id = textClip().id
        assertTrue(LASTING_TEXT in tools())
        tool(LASTING_TEXT)
        val videoEnd = com.vedit.core.model.timeline.LastingText.videoEndUs(timeline)
        assertTrue(videoEnd > 0)
        textClip().let { c ->
            assertTrue(c.lasting)
            assertEquals(id, c.id)
            assertEquals(0L, c.startUs)
            assertEquals(videoEnd, c.endUs)
        }
        assertEquals("still selected, tools still showing", setOf(id), vm.view.value.selection)
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(LASTING_TEXT))
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).let { assertEquals("on", it) }
        // Off: it stays where it is, as normal timed text; undo brings lasting back.
        tool(LASTING_TEXT)
        assertTrue(!textClip().lasting)
        assertEquals(videoEnd, textClip().endUs)
        vm.undo(); compose.waitForIdle()
        assertTrue(textClip().lasting)
    }

    @Test fun textClipToolsOpenTheSheetAndStyleReopensTheLastTab() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool("Text"); done()
        val clipTools = tools()
        assertEquals(TOOLBAR_BACK, clipTools.first())
        for (t in listOf("Edit text", "Style", "Presets", "Transform", "Layer", "Opacity", "Blend", "Split", "Delete")) assertTrue("$t in $clipTools", t in clipTools)
        // M3 Part C (owner request): no separate Font button; the sheet's Fonts tab replaces it.
        for (t in listOf("Font", "Crop", "Flip", "Canvas", "Replace", "Speed", "Alignment")) assertTrue("no $t for text", t !in clipTools)
        // Presets opens its tab; Style then reopens the tab used last, whichever it was.
        for ((open, inSheet, expected) in listOf(
            Triple("Presets", null, TextTab.PRESETS),
            Triple("Style", null, TextTab.PRESETS),
            Triple("Style", "Fonts", TextTab.FONTS),
            Triple("Style", null, TextTab.FONTS),
            Triple("Style", "Styles", TextTab.STYLES),
            Triple("Style", null, TextTab.STYLES),
        )) {
            tool(open)
            assertEquals(ClipLevel.TEXT_EDIT, vm.view.value.clipLevel)
            assertTrue("the sheet replaces the toolbar", compose.onAllNodes(hasTestTag(BOTTOM_TOOLBAR_TAG)).fetchSemanticsNodes().isEmpty())
            if (inSheet != null) {
                compose.onAllNodes(hasText(inSheet) and hasClickAction() and !hasSetTextAction())[0].performClick(); compose.waitForIdle()
            }
            assertEquals("$open then $inSheet", expected, vm.view.value.textTab)
            done()
            assertEquals(clipTools, tools())
        }
        tool("Opacity")
        assertEquals(TOOLBAR_BACK, tools().first())
        back()
        back() // deselects
        assertTrue(vm.view.value.selection.isEmpty())
    }

    @Test fun tapSelectsTheTopmostClipAndEmptyCanvasDeselects() {
        dropOfflineSong()
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool("Text"); done()
        vm.actions.clearSelection(); compose.waitForIdle()
        val text = textClip().id
        val video = timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }.id
        tapPreview(0.5f, 0.5f)
        assertEquals("the text is on top of the video", setOf(text), vm.view.value.selection)
        tapPreview(0.08f, 0.1f)
        assertEquals("away from the text, the video underneath", setOf(video), vm.view.value.selection)
        // Between the video (0–8 s) and the photo (10–15 s) the canvas is empty: a tap deselects.
        vm.setPlayhead(9_000_000); compose.waitForIdle()
        tapPreview(0.5f, 0.5f)
        assertTrue(vm.view.value.selection.isEmpty())
    }

    @Test fun relinkBannerSitsAtTheTopAndTheRestOfThePreviewStaysTouchable() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        waitFor { vm.offline.value != null }
        compose.waitForIdle()
        val banner = compose.onNodeWithContentDescription(OFFLINE_BANNER_DESCRIPTION).fetchSemanticsNode().boundsInRoot
        val preview = compose.onNode(hasContentDescription("Preview")).fetchSemanticsNode().boundsInRoot
        assertTrue("banner at the top: $banner in $preview", banner.top - preview.top < 12 * compose.density.density)
        assertTrue("banner is compact: ${banner.height} of ${preview.height}", banner.height < preview.height * 0.25f)
        // A tap in the middle of the preview reaches the clip there.
        tapPreview(0.5f, 0.6f)
        val video = timeline.allClips().map { it.second }.single { it.kind == ClipKind.VIDEO }.id
        assertEquals(setOf(video), vm.view.value.selection)
        compose.onNode(hasText("Relink") and hasClickAction()).assertExistsCompat()
    }

    @Test fun noToolbarLabelIsCutShortAtAnyLevel() {
        val checked = mutableSetOf<String>()
        fun check(where: String) { assertToolLabelsFit(compose, where, checked) }
        check("main")
        for (group in listOf("Add track", "Aspect ratio", "Playhead", "Markers", "In/Out", "Edit options", "Subtitles")) {
            tool(group); check(group); back()
        }
        val video = timeline.allClips().map { it.second }.first { it.kind == ClipKind.VIDEO }
        vm.actions.select(video.id); check("video clip")
        for (level in listOf("Transform", "Stretch", "Crop", "Flip", "Opacity", "Canvas", "Speed", "Blend")) { tool(level); check(level); back() }
        vm.actions.clearSelection(); compose.waitForIdle()
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool("Text"); done(); check("text clip")
        for (level in listOf("Layer", "Transform", "Stretch")) { tool(level); check(level); back() }
        assertTrue("checked: $checked", checked.containsAll(listOf("Aspect ratio", "Edit options", "Forward one frame", "Duplicate", "Ripple delete", "Bring to front")))
    }

    @Test fun srtImportReportsLineNumbersAndExportsTheTrackBack() {
        val dir = File(context.cacheDir, "srt").apply { mkdirs() }
        val bad = File(dir, "bad.srt").apply { writeText("1\r\n00:00:01,000 --> 00:00:02,000\r\nOne\r\n\r\n2\r\n00:00:03,000 -> 00:00:04,000\r\nTwo\r\n") }
        vm.text.importSrt(Uri.fromFile(bad))
        waitFor { vm.message.value != null }
        val message = vm.message.value!!.text
        assertTrue(message, message.contains("Line 6"))
        assertTrue("nothing imported", timeline.tracks.none { it.kind == TrackKind.SUBTITLE })

        val good = File(dir, "talk.srt").apply { writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "1\n00:00:01,000 --> 00:00:02,500\nHello\nthere\n\n2\n00:00:02,000 --> 00:00:04,000\nOverlap\n".toByteArray()) }
        vm.text.importSrt(Uri.fromFile(good))
        waitFor { timeline.tracks.any { it.kind == TrackKind.SUBTITLE } }
        val subs = timeline.tracks.filter { it.kind == TrackKind.SUBTITLE }
        assertEquals("overlapping cues go on a second track", 2, subs.size)
        val first = subs.flatMap { it.clips }.minBy { it.startUs }
        assertEquals("Hello\nthere", first.text)

        // Edit one cue's text and timing, then export its track.
        vm.actions.select(first.id); compose.waitForIdle()
        vm.text.setText("Hi there")
        vm.text.setTiming(1_000_000, 1_900_000)
        compose.waitForIdle()
        val out = File(dir, "out.srt")
        vm.text.exportSrt(timeline.trackOf(first.id)!!.id, Uri.fromFile(out))
        waitFor { out.isFile && out.length() > 0 }
        assertEquals("1\r\n00:00:01,000 --> 00:00:01,900\r\nHi there\r\n\r\n", out.readText())
    }

    @Test fun anImportedFontIsCopiedRecordedInTheProjectAndUsed() {
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        tool("Text"); done()
        val file = File(context.cacheDir, "MyFont.ttf")
        context.assets.open("fonts/Pacifico-Regular.ttf").use { input -> file.outputStream().use { input.copyTo(it) } }
        vm.text.importFont(Uri.fromFile(file))
        waitFor { session.manifest.value.fonts.isNotEmpty() }
        val font = session.manifest.value.fonts.single()
        assertEquals("MyFont", font.name)
        waitFor { textClip().textStyle?.fontId == font.id }
        assertNotNull(vm.text.renderer.fonts.fileOf(font.id))
        tool("Style")
        compose.onAllNodes(hasText("Fonts") and hasClickAction() and !hasSetTextAction())[0].performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Fonts My Fonts").performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Font MyFont").assertExistsCompat()
        compose.onAllNodesWithContentDescription("Font Lato").assertCountEquals(0)
    }
}

/**
 * Every toolbar label on screen is laid out whole: at most two lines, broken only between words, no
 * ellipsis, no line wider than its button and nothing below the bar's height (owner request, Part B).
 */
fun assertToolLabelsFit(compose: androidx.compose.ui.test.junit4.ComposeContentTestRule, where: String, checked: MutableSet<String>) {
    compose.waitForIdle()
    for (node in compose.onAllNodes(hasTestTag(TOOL_LABEL_TAG), useUnmergedTree = true).fetchSemanticsNodes()) {
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val r = results.single()
        val label = r.layoutInput.text.text
        assertTrue("$where: \"$label\" is taller than its space: ${r.size} lines ${r.lineCount} in ${r.layoutInput.constraints} h=${r.multiParagraph.height} density=${compose.density}", !r.didOverflowHeight)
        assertEquals("$where: \"$label\" is cut", label.length, r.getLineEnd(r.lineCount - 1, visibleEnd = true))
        for (line in 0 until r.lineCount) {
            assertTrue("$where: \"$label\" is ellipsized", !r.isLineEllipsized(line))
            assertTrue("$where: \"$label\" line $line is wider than the label", r.getLineRight(line) - r.getLineLeft(line) <= node.size.width + 1)
        }
        assertTrue("$where: \"$label\" takes ${r.lineCount} lines", r.lineCount <= 2)
        for (line in 0 until r.lineCount - 1) {
            val end = r.getLineEnd(line)
            assertTrue("$where: \"$label\" breaks inside a word", label[end - 1] == ' ' || label[end] == ' ')
        }
        checked += label
    }
}

internal fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() { fetchSemanticsNode() }
