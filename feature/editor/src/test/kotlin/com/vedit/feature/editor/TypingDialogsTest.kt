package com.vedit.feature.editor

import android.content.Context
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.ui.TextInputDialog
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
 * M4 Part B: the tap-to-type dialogs (Volume, Fade, Transform › Advanced, Voice effects Strength, Audio effects) open
 * and close repeatedly without their window laying out again frame after frame. In Part A, CI memory ran away while
 * the Volume dialog was open: Material's outlined field cut its outline to its floating label's measured size, and a
 * label too long for one line never settled, so the field measured itself on every frame, and every window layout in
 * Robolectric allocates a new native surface. The description is now plain text above the field.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class TypingDialogsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var graph: EditorTestGraph? = null

    @After fun tearDown() { graph?.close() }

    /** The newest window's root view (the dialog's, while one is open). */
    @Suppress("UNCHECKED_CAST")
    private fun topWindow(): View {
        val wmg = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val views = wmg.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(wmg) as List<View>
        return views.last()
    }

    private fun windowCount(): Int {
        val wmg = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        return (wmg.javaClass.getDeclaredField("mViews").apply { isAccessible = true }.get(wmg) as List<*>).size
    }

    private fun rssMb(): Long = java.io.File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmRSS") }
        ?.filter { it.isDigit() }?.toLong()?.div(1024) ?: -1

    /**
     * With a dialog just opened by [open]: counts its window's layout passes over a second of frames (stopping early
     * past [LIMIT]), then cancels it. Returns the count.
     */
    private fun layoutsWhileOpen(name: String, open: () -> Unit): Int {
        val windows = windowCount()
        open()
        compose.waitForIdle()
        assertEquals("$name opens a dialog window", windows + 1, windowCount())
        val decor = topWindow()
        var layouts = 0
        val listener = ViewTreeObserver.OnGlobalLayoutListener { layouts++ }
        decor.viewTreeObserver.addOnGlobalLayoutListener(listener)
        for (step in 1..10) {
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
            if (layouts > LIMIT) break
        }
        decor.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        compose.onNode(hasText("Cancel") and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals("$name closes", windows, windowCount())
        return layouts
    }

    private fun check(results: MutableList<String>, name: String, rounds: Int, open: () -> Unit) {
        repeat(rounds) { round ->
            val n = layoutsWhileOpen(name, open)
            results += "$name #${round + 1}: $n layouts"
            assertTrue("$name #${round + 1}: the dialog window laid out $n times in a second while nothing changed", n <= LIMIT)
        }
    }

    @Test fun aTypingDialogWithALongDescriptionSettles() {
        var open by mutableStateOf(false)
        compose.setContent {
            VeditTheme {
                if (open) TextInputDialog("Volume", "Percent: 0 is silent, 100 as recorded, up to 1000, typed as a whole number or with decimals",
                    "100", "Set", { open = false }, { open = false })
            }
        }
        compose.waitForIdle()
        val results = ArrayList<String>()
        check(results, "long description", 5) { open = true }
        compose.onNode(hasText("Percent: 0 is silent", substring = true)).assertDoesNotExist()
        Log.i(TAG, results.joinToString("; "))
    }

    @Test fun volumeFadeTransformAndEffectsDialogsOpenRepeatedlyWithoutRunningAway() {
        preloadClassesForNativeGraphics()
        val g = EditorTestGraph(context).also { graph = it }
        val vm = g.viewModel(g.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        val session: ProjectSession = (vm.load.value as EditorLoad.Ready).session
        val clips = { session.manifest.value.timeline.allClips().map { it.second }.toList() }
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        val videoId = clips().single { it.kind == ClipKind.VIDEO }.id
        compose.waitForIdle()
        waitFor { vm.offline.value == null }
        vm.actions.select(videoId); compose.waitForIdle()
        fun tool(label: String) {
            compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        fun tapValue(ruler: String) = { compose.onNodeWithTag(rulerValueTag(ruler)).performClick(); Unit }

        val results = ArrayList<String>()
        val rssStart = rssMb()
        tool("Volume")
        check(results, "Volume", 5, tapValue(RULER_VOLUME))
        compose.onNode(hasContentDescription(VOLUME_DONE)).performClick(); compose.waitForIdle()
        tool(FADE_TOOL)
        check(results, "Fade in", 3, tapValue(RULER_FADE_IN))
        check(results, "Fade out", 3, tapValue(RULER_FADE_OUT))
        compose.onNode(hasContentDescription(FADE_DONE)).performClick(); compose.waitForIdle()
        tool(VOICE_EFFECTS_TOOL)
        assertTrue(vm.soundFx.set { it.copy(voice = com.vedit.core.model.audio.VoicePreset.ROBOT) }); compose.waitForIdle()
        check(results, "Strength", 3, tapValue(RULER_STRENGTH))
        compose.onNode(hasContentDescription(VOICE_DONE)).performClick(); compose.waitForIdle()
        tool(AUDIO_EFFECTS_TOOL)
        check(results, "Bass", 3, tapValue(RULER_BASS))
        compose.onNode(hasContentDescription(AUDIO_FX_DONE)).performClick(); compose.waitForIdle()
        tool("Transform"); tool("Advanced")
        check(results, "X axis", 3, tapValue(RULER_X))
        check(results, "Y axis", 3, tapValue(RULER_Y))
        val rssEnd = rssMb()
        Log.i(TAG, results.joinToString("; ") + "; RSS $rssStart → $rssEnd MB")
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
    }

    private companion object {
        const val TAG = "TypingDialogsTest"
        /** A dialog lays out a few times while it opens; a second of frames re-laying out would be 60. */
        const val LIMIT = 8
    }
}
