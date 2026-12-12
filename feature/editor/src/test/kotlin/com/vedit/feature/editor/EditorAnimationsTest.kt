package com.vedit.feature.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.TextAnimPresets
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.ui.VeditTheme
import com.vedit.engine.render.text.AnimTileSource
import com.vedit.engine.render.text.TileFrames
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
import java.util.Collections

/**
 * TXT-07 at the GT 50 Pro's size (1208×2644 px): the Animations tab with search, bookmarks and the In, Out,
 * Loop and Captions tabs; 4 moving tiles per row with None first; a tap applies and plays; the duration bar
 * sets In and Out; Loop shows the speed slider; search covers every tab; bookmarks persist; undo works.
 * The tiles here come from a stand-in (Robolectric has no GPU); the GPU tiles are checked on the emulator.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorAnimationsTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private val played = ArrayList<Pair<Long, Long>>()
    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

    /** Three frames, each a different shade, so a moving tile can be told from a still one. */
    private val tiles = object : AnimTileSource {
        override suspend fun frames(presetId: String?, tab: AnimTab): TileFrames {
            asked += presetId ?: "none"
            return TileFrames((0 until 3).map { i -> Bitmap.createBitmap(18, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF000000.toInt() or (i * 0x404040)) } }, 30)
        }
    }

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        vm.animations.tiles = tiles
        // No audio clock under Robolectric: record the range instead, and end it straight away.
        vm.animations.player = { from, until, onEnd -> played += from to until; vm.setPlayhead(until); onEnd() }
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        vm.text.addText(); compose.waitForIdle()
        click(TEXT_DONE)
        tool("Animation")
    }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private fun textClip() = session.manifest.value.timeline.allClips().map { it.second }.single { it.kind == ClipKind.TEXT }
    private fun anim() = textClip().animation
    private fun node(d: String) = compose.onNodeWithContentDescription(d)
    private fun SemanticsNodeInteraction.scrolled() = apply { runCatching { performScrollTo() } }
    private fun click(d: String) { shown(d).performClick(); compose.waitForIdle() }
    /** [d], scrolled into view (tiles in the lazy grid exist only once scrolled to). */
    private fun shown(d: String): SemanticsNodeInteraction {
        if (compose.onAllNodesWithContentDescription(d).fetchSemanticsNodes().isEmpty()) {
            runCatching { node(ANIM_GRID).performScrollToNode(hasContentDescription(d)) }
            compose.waitForIdle()
        }
        return node(d).scrolled()
    }
    private fun state(d: String) = node(d).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun tiles() = compose.onAllNodes(hasContentDescription(" animation ", substring = true) or hasContentDescription("No ", substring = true)).fetchSemanticsNodes()
        .filter { (it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: "").let { d -> d.contains(" animation ") || d.startsWith("No ") } }

    @Test fun theTabHasSearchBookmarksAndFourTabsWithFourTilesPerRowNoneFirst() {
        assertEquals(TextTab.ANIMATIONS, vm.view.value.textTab)
        for (d in listOf(ANIM_SEARCH, ANIM_BOOKMARKS, "In animations", "Out animations", "Loop animations", "Captions animations")) {
            val b = node(d).fetchSemanticsNode().boundsInRoot
            assertTrue("$d is 48 dp high", b.height / compose.density.density >= 47.5f)
        }
        assertEquals("selected", state("In animations"))
        val shown = tiles()
        assertEquals("No In animation", shown.first().config[SemanticsProperties.ContentDescription].first())
        // Four per row: the first four share a top, the fifth starts a new row under the first.
        val tops = shown.take(5).map { it.boundsInRoot.top }
        assertEquals(1, tops.take(4).distinct().size)
        assertTrue(tops[4] > tops[0])
        assertEquals(shown[0].boundsInRoot.left, shown[4].boundsInRoot.left, 1f)
        // Tiles move: their frame changes over time.
        val frame = compose.onAllNodes(hasContentDescription("In animation Fade In")).fetchSemanticsNodes().size
        assertEquals(1, frame)
        val first = frames()
        // Tiles move on the wall clock: within a few seconds a tile shows another frame.
        var later = first
        waitFor(5_000) { compose.waitForIdle(); later = frames(); later != first }
        assertTrue("tiles cycle frames: $first then $later", first != later)
        assertTrue("only tiles on screen ask for frames (${asked.size} of ${TextAnimPresets.IN.size})", asked.size < TextAnimPresets.IN.size)
    }

    private fun frames(): List<String> = compose.onAllNodes(hasContentDescription(" animation ", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        .take(4).flatMap { n -> n.children.flatMap { c -> listOfNotNull(c.config.getOrNull(SemanticsProperties.StateDescription)) + c.children.mapNotNull { it.config.getOrNull(SemanticsProperties.StateDescription) } } }

    @Test fun tappingATileAppliesItPlaysItOnceAndNoneRemovesIt() {
        click("In animation Fade In")
        assertEquals("in.fade_in", anim()!!.inId)
        assertTrue(state("In animation Fade In")!!.contains("selected"))
        val clip = textClip()
        assertEquals(clip.startUs to clip.startUs + 500_000, played.last())
        // The playhead comes back to where it was.
        assertEquals(2_000_000L, vm.view.value.playheadUs)
        click("Out animations")
        click("Out animation Slide Down Out")
        assertEquals(clip.endUs - 500_000 to clip.endUs, played.last())
        assertEquals("out.slide_down_out", anim()!!.outId)
        click("No Out animation")
        assertNull(anim()!!.outId)
        click("In animations")
        click("No In animation")
        assertNull("nothing left: stored as no animation", anim())
        // Undo brings it back.
        vm.undo(); compose.waitForIdle()
        assertEquals("in.fade_in", anim()!!.inId)
    }

    @Test fun theDurationBarSetsInFromTheLeftAndOutFromTheRight() {
        click("In animation Fade In")
        click("Out animations")
        click("Out animation Fade Out")
        assertEquals("In 0.5s · Out 0.5s", state(ANIM_DURATION_BAR))
        val bar = node(ANIM_DURATION_BAR).fetchSemanticsNode().boundsInRoot
        val clipUs = textClip().endUs - textClip().startUs
        // Drag the teal end from 0.5 s to about 1.2 s.
        node(ANIM_DURATION_BAR).performTouchInput {
            val x0 = width * (500_000f / clipUs)
            down(Offset(x0, height / 2f))
            for (i in 1..10) moveTo(Offset(x0 + (width * (700_000f / clipUs)) * i / 10, height / 2f))
            up()
        }
        compose.waitForIdle()
        assertTrue("In longer: ${anim()!!.inUs}", anim()!!.inUs in 1_100_000..1_300_000)
        assertEquals(500_000L, anim()!!.outUs)
        // The red end from the right: Out to about 1 s.
        node(ANIM_DURATION_BAR).performTouchInput {
            val x0 = width * ((clipUs - 500_000f) / clipUs)
            down(Offset(x0, height / 2f))
            for (i in 1..10) moveTo(Offset(x0 - (width * (500_000f / clipUs)) * i / 10, height / 2f))
            up()
        }
        compose.waitForIdle()
        assertTrue("Out longer: ${anim()!!.outUs}", anim()!!.outUs in 900_000..1_100_000)
        assertTrue("In + Out within the clip", anim()!!.inUs + anim()!!.outUs <= clipUs)
        assertTrue(bar.width > 0)
    }

    @Test fun loopShowsTheSpeedSliderAndCaptionsTheHighlightColour() {
        click("Loop animations")
        compose.onAllNodesWithContentDescription(ANIM_DURATION_BAR).assertCountEquals(0)
        click("Loop animation Donut")
        node(ANIM_SPEED).performSemanticsAction(SemanticsActions.SetProgress) { it(2.0f) }
        compose.waitForIdle()
        assertEquals(2.0, anim()!!.loopSpeed, 1e-6)
        assertEquals("loop.donut", anim()!!.loopId)
        click("Captions animations")
        compose.onAllNodesWithContentDescription("Highlight Red").assertCountEquals(0)
        click("Captions animation Simple Karaoke")
        click("Highlight Red")
        assertEquals(TEXT_COLOURS.first { it.first == "Red" }.second and 0xFFFFFF, anim()!!.highlightColor and 0xFFFFFF)
    }

    @Test fun searchFiltersAcrossTabsAndBookmarksPersist() {
        click(ANIM_SEARCH)
        node(ANIM_SEARCH_FIELD).performTextReplacement("flip")
        compose.waitForIdle()
        val names = compose.onAllNodes(hasContentDescription(" animation Flip", substring = true)).fetchSemanticsNodes()
        assertTrue("flips found: ${names.size}", names.isNotEmpty())
        assertEquals(10, TextAnimPresets.search("flip").size)
        shown("Out animation Flip Out Up").fetchSemanticsNode()
        shown("In animation Flip Up").fetchSemanticsNode()
        // Bookmark two by pressing and holding.
        shown("In animation Flip Up").performTouchInput { longClick() }
        compose.waitForIdle()
        waitFor { vm.animations.bookmarks.value.size == 1 }
        shown("Out animation Flip Out Up").performTouchInput { longClick() }
        waitFor { vm.animations.bookmarks.value.size == 2 }
        click(ANIM_BOOKMARKS)
        compose.waitForIdle()
        shown("In animation Flip Up").fetchSemanticsNode()
        shown("Out animation Flip Out Up").fetchSemanticsNode()
        // Saved in app settings, so a new editor (and any project) sees them.
        val again = graph.offMain { graph.settings.current().animationBookmarks }
        assertEquals(listOf("in.flip_up", "out.flip_out_up"), again)
    }

    @Test fun aSubtitleCueAnimatesItsWholeTrack() {
        vm.edit { t, fm -> TextEdits.importCues(t, fm, listOf(SrtCue(0, 1500, "One"), SrtCue(2000, 3500, "Two")), "Subs") }
        compose.waitForIdle()
        val cue = session.manifest.value.timeline.allClips().map { it.second }.first { it.kind == ClipKind.SUBTITLE }
        vm.updateView { it.copy(selection = setOf(cue.id)) }
        vm.text.openSheet(TextTab.ANIMATIONS); compose.waitForIdle()
        click("Captions animations")
        click("Captions animation Word Highlight")
        val track = session.manifest.value.timeline.trackOf(cue.id)!!
        assertEquals("cap.word_highlight", track.animation!!.captionId)
        assertTrue(track.clips.all { it.animation == null })
    }
}
