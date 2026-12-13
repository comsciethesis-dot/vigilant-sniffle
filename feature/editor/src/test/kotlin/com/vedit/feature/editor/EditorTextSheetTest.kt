package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.TextAlign
import com.vedit.core.model.text.TextCase
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * M3 Part B2, the text sheet at the GT 50 Pro's size (1208×2644 px): the handle expands and collapses it
 * with the preview kept in view, the Fonts, Styles and Presets tabs open, every Styles sub-tab shows its
 * controls and they change the clip, and the full-screen field edits the same text.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorTextSheetTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        File(context.filesDir, TextPresetStore.FILE_NAME).delete()
        File(context.filesDir, FontLibraryStore.FILE_NAME).delete()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        compose.waitForIdle()
        vm.setPlayhead(2_000_000); compose.waitForIdle()
        vm.text.addText(); compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private fun textClip() = session.manifest.value.timeline.allClips().map { it.second }.single { it.kind == ClipKind.TEXT }
    private fun style() = textClip().textStyle!!
    private fun node(description: String) = compose.onNodeWithContentDescription(description)
    private fun click(description: String) { node(description).scrolled().performClick(); compose.waitForIdle() }
    /** Scrolls [this] into view if it is in a scrolling list. */
    private fun SemanticsNodeInteraction.scrolled(): SemanticsNodeInteraction = apply { runCatching { performScrollTo() } }
    private fun exists(description: String) = node(description).fetchSemanticsNode()
    private fun tab(label: String) {
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).scrolled().performClick()
        compose.waitForIdle()
    }
    private fun heightDp(description: String) = node(description).fetchSemanticsNode().boundsInRoot.height / compose.density.density
    private fun handleState() = node(TEXT_SHEET_HANDLE).fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    private fun dragHandle(dyPx: Float) {
        node(TEXT_SHEET_HANDLE).performTouchInput {
            down(center)
            for (i in 1..12) moveBy(Offset(0f, dyPx / 12))
            up()
        }
        compose.waitForIdle()
    }

    private fun slide(description: String, value: Float) {
        node(description).scrolled().performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        compose.waitForIdle()
    }

    @Test fun theHandleExpandsAndCollapsesTheSheetAndThePreviewStaysInView() {
        val screen = 881f
        assertEquals("half by default", SheetStop.HALF.label, handleState())
        val half = heightDp(TEXT_SHEET_TAG)
        assertTrue("about half: $half", half in screen * 0.4f..screen * 0.55f)
        exists(TEXT_INPUT_DESCRIPTION)

        dragHandle(-1500f)
        assertEquals(SheetStop.FULL.label, handleState())
        assertTrue("nearly the full height: ${heightDp(TEXT_SHEET_TAG)}", heightDp(TEXT_SHEET_TAG) > screen * 0.7f)
        // The preview stays above with the whole canvas, so the text stays in view.
        val preview = node("Preview").fetchSemanticsNode().boundsInRoot
        val canvas = compose.onNode(hasContentDescription("Canvas ", substring = true)).fetchSemanticsNode().boundsInRoot
        assertTrue("preview visible: ${preview.height / compose.density.density} dp", preview.height / compose.density.density >= 119f)
        assertTrue("canvas inside the preview: $canvas in $preview", canvas.top >= preview.top - 1 && canvas.bottom <= preview.bottom + 1)

        dragHandle(3000f)
        assertEquals(SheetStop.COLLAPSED.label, handleState())
        assertEquals(TEXT_SHEET_COLLAPSED.value, heightDp(TEXT_SHEET_TAG), 1f)
        exists(TEXT_INPUT_DESCRIPTION)
        exists(TEXT_DONE)
        compose.onAllNodes(hasText("Fonts") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertCountEquals(0)

        dragHandle(-half * compose.density.density * 0.8f)
        assertEquals(SheetStop.HALF.label, handleState())
        compose.onNode(hasText("Fonts") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNode()
    }

    @Test fun theFullScreenFieldEditsTheSameTextAndTheCheckMarkRecordsItOnce() {
        click(TEXT_FULL_SCREEN)
        node("$TEXT_INPUT_DESCRIPTION, full screen").performTextReplacement("A longer line\nand a second one")
        compose.waitForIdle()
        assertEquals("live in the preview, not yet an edit", "Text", textClip().text)
        click(TEXT_FULL_SCREEN_EXIT)
        compose.onAllNodesWithContentDescription("$TEXT_INPUT_DESCRIPTION, full screen").assertCountEquals(0)
        val field = node(TEXT_INPUT_DESCRIPTION).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("A longer line\nand a second one", field)
        click(TEXT_DONE)
        assertEquals("A longer line\nand a second one", textClip().text)
        assertEquals(null, vm.view.value.clipLevel)
        vm.undo(); compose.waitForIdle()
        assertEquals("one undo step for the typing", "Text", textClip().text)
    }

    @Test fun fontsTabHasAGridWithImportFirstChipsAndSearch() {
        dragHandle(-1500f)
        tab("Fonts")
        assertEquals(TextTab.FONTS, vm.view.value.textTab)
        exists("Import font")
        for (f in FontFilter.entries) exists("Fonts ${f.label}")
        exists("Sort fonts A to Z")
        // Two columns: the import tile and the first font share a row; the second font is on the next row.
        val import = node("Import font").fetchSemanticsNode().boundsInRoot
        val first = node("Font ${BundledFonts.ALL[0].name}").fetchSemanticsNode().boundsInRoot
        val second = node("Font ${BundledFonts.ALL[1].name}").fetchSemanticsNode().boundsInRoot
        assertEquals(import.top, first.top, 1f)
        assertTrue("second font on the next row", second.top > import.bottom)

        click("Fonts Handwritten & Signature")
        exists("Font Pacifico"); exists("Font Dancing Script")
        compose.onAllNodesWithContentDescription("Font Lato").assertCountEquals(0)
        click("Fonts All")
        node("Search fonts").performTextReplacement("paci")
        compose.waitForIdle()
        exists("Font Pacifico")
        compose.onAllNodesWithContentDescription("Font Anton").assertCountEquals(0)
        click("Font Pacifico")
        assertEquals("pacifico", style().fontId)
    }

    @Test fun favouritesAndRecentFontsAreKeptAndChangingTheFontKeepsTheRestOfTheStyle() {
        vm.text.changeStyle { it.copy(strokeWidth = 0.1, shadow = true, weight = 700, gradient = true) }
        compose.waitForIdle()
        dragHandle(-1500f)
        tab("Fonts")
        node("Search fonts").performTextReplacement("orbit")
        compose.waitForIdle()
        click("Add Orbitron to favourites")
        click("Font Orbitron")
        val s = style()
        assertEquals("orbitron", s.fontId)
        assertEquals(0.1, s.strokeWidth, 1e-9)
        assertTrue(s.shadow && s.gradient)
        assertEquals(700, s.weight)
        node("Search fonts").performTextReplacement("")
        compose.waitForIdle()
        click("Fonts Favourites")
        exists("Font Orbitron")
        compose.onAllNodesWithContentDescription("Font Lato").assertCountEquals(0)
        click("Fonts Recent")
        exists("Font Orbitron")
        waitFor { compose.waitForIdle(); vm.text.fontLibrary.state.value.let { "orbitron" in it.favorites && it.recent.firstOrNull() == "orbitron" } }
        // A new store reads the same file: favourites and recent fonts survive the session.
        val again = FontLibraryStore(java.io.File(context.filesDir, FontLibraryStore.FILE_NAME)).load()
        assertEquals(listOf("orbitron"), again.favorites)
        assertEquals("orbitron", again.recent.first())
    }

    @Test fun everyStylesSubTabShowsItsControlsAndChangesTheClip() {
        dragHandle(-1500f)
        tab("Styles")
        exists("Quick style None")
        exists("Quick style Neon")
        val controls = mapOf(
            StyleTab.TEXT to listOf("Colour Yellow", "Custom colour", "Text size", "Text opacity"),
            StyleTab.GRADIENT to listOf("Gradient", "Gradient Sunset", "Gradient colour 1", "Add gradient colour", "Gradient angle"),
            StyleTab.STROKE to listOf("Colour Black", "Stroke width", "Outline Thin", "Outline Extra thick"),
            StyleTab.GLOW to listOf("Glow", "Colour Pink", "Glow intensity", "Glow size"),
            StyleTab.BACKGROUND to listOf("Background", "Colour White", "Background opacity", "Corner radius", "Background padding"),
            StyleTab.SHADOW to listOf("Shadow", "Colour Black", "Shadow opacity", "Shadow blur", "Shadow distance", "Shadow angle"),
            StyleTab.SPACING to listOf("Letter spacing", "Line spacing", "Align Left", "Align Centre", "Align Right", "Direction Right to left"),
            StyleTab.BOLD_ITALIC to listOf("Bold", "Italic", "Underline", "Strikethrough", "Font weight"),
            StyleTab.CASE to TextCase.entries.map { "Case ${it.label}" },
        )
        for ((sub, wanted) in controls) {
            tab(sub.label)
            assertEquals(sub, vm.view.value.styleTab)
            for (d in wanted) node(d).scrolled().fetchSemanticsNode()
        }
        // Each sub-tab's controls stack vertically: no control starts to the right of another's end.
        tab("Shadow")
        node("Shadow angle").scrolled()
        val sliders = listOf("Shadow opacity", "Shadow blur", "Shadow distance", "Shadow angle").map { node(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("stacked: $sliders", sliders.zipWithNext().all { (a, b) -> b.top >= a.bottom - 1 })

        tab("Text"); click("Colour Yellow")
        assertEquals(0xFFFFEB3B, style().color)
        click("Custom colour"); slide("Custom hue", 200f)
        assertNotEquals(0xFFFFEB3B, style().color)
        tab("Glow"); click("Glow")
        assertTrue(style().glow)
        slide("Glow size", 0.4f)
        assertEquals(0.4, style().glowSize, 1e-3)
        tab("Shadow")
        val before = session.manifest.value.timeline
        slide("Shadow angle", 200f)
        assertTrue(style().shadow)
        assertEquals(200.0, style().shadowAngle, 0.5)
        vm.undo(); compose.waitForIdle()
        assertEquals("a slider is one undo step", before, session.manifest.value.timeline)
        tab("Spacing"); click("Align Left")
        assertEquals(TextAlign.LEFT, style().align)
        tab("Bold italic"); click("Underline"); click("Bold")
        assertTrue(style().underline && style().bold)
        tab("Case"); click("Case UPPER")
        assertEquals(TextCase.UPPER, style().textCase)
        click("Quick style None")
        assertEquals(TextCase.AS_TYPED, style().textCase)
        assertTrue(!style().underline && !style().glow)
    }

    @Test fun presetsTabAppliesBuiltInsAndSavesAndDeletesTheOwnersStyles() {
        dragHandle(-1500f)
        tab("Presets")
        exists("Save current style")
        click("Preset Neon")
        assertEquals("pacifico", style().fontId)
        assertTrue(style().glow)
        val neon = style()
        click("Save current style")
        waitFor { vm.text.presets.presets.value.isNotEmpty() }
        compose.waitForIdle()
        assertEquals(neon, vm.text.presets.presets.value.single().style)
        assertTrue(File(context.filesDir, TextPresetStore.FILE_NAME).isFile)
        // Saved styles survive a restart of the store (a new app process).
        assertEquals(neon, TextPresetStore(File(context.filesDir, TextPresetStore.FILE_NAME)).load().single().style)
        click("Preset Plain")
        assertTrue(!style().glow)
        click("Preset My style 1")
        assertEquals(neon, style())
        click("Delete preset My style 1")
        waitFor { vm.text.presets.presets.value.isEmpty() }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Preset My style 1").assertCountEquals(0)
    }

    @Test fun theSheetLabelsAndTargetsAreReadable() {
        dragHandle(-1500f)
        for (label in TextTab.entries.map { it.label }) {
            val n = compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNode()
            assertTrue("$label tab is 48 dp: ${n.boundsInRoot.height}", n.boundsInRoot.height / compose.density.density >= 47.5f)
        }
        for (d in listOf(TEXT_SHEET_HANDLE, TEXT_DONE, TEXT_FULL_SCREEN)) {
            val b = node(d).fetchSemanticsNode().boundsInRoot
            assertTrue("$d is at least 48 dp: $b", b.height / compose.density.density >= 47.5f && b.width / compose.density.density >= 47.5f)
        }
        assertEquals(TAB_LABEL_SIZE.value, 14f, 0f)
        assertTrue(compose.onAllNodes(hasTestTag(BOTTOM_TOOLBAR_TAG)).fetchSemanticsNodes().isEmpty())
    }
}
