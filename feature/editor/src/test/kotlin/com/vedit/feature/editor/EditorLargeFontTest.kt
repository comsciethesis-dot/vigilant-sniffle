package com.vedit.feature.editor

import android.content.Context
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.ui.VeditTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Toolbar labels still fit when the phone's font size is raised to 130% (owner request, Part B). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi", fontScale = 1.3f)
class EditorLargeFontTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready }
        compose.waitForIdle()
    }

    @After fun tearDown() = graph.close()

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test fun labelsFitAtALargerFontSize() {
        assertTrue("font scale ${compose.density.fontScale}", compose.density.fontScale > 1.25f)
        val checked = mutableSetOf<String>()
        assertToolLabelsFit(compose, "main", checked)
        for (group in listOf("Playhead", "Edit options", "Subtitles")) {
            tool(group); assertToolLabelsFit(compose, group, checked)
            compose.onNodeWithContentDescription(TOOLBAR_BACK).performClick(); compose.waitForIdle()
        }
        val session = (vm.load.value as EditorLoad.Ready).session
        val video = session.manifest.value.timeline.allClips().map { it.second }.first { it.kind == ClipKind.VIDEO }
        vm.actions.select(video.id); assertToolLabelsFit(compose, "video clip", checked)
        assertTrue(checked.containsAll(listOf("Aspect ratio", "Forward one frame", "Ripple delete")))
    }
}
