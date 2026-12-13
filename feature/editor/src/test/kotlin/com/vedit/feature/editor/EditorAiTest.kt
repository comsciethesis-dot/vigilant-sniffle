package com.vedit.feature.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.ai.runtime.AiService
import com.vedit.core.data.ProjectSession
import com.vedit.core.model.ai.AiModelFile
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.SourceSpan
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipEdits
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.project.ai.ModelStore
import com.vedit.core.ui.VeditTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Milestone 7 Part B in the editor: the AI tools show only when their models are imported, and Cut pauses shows its
 * suggestion (pauses by length) before cutting them as one edit. The engine itself is tested on the emulator
 * (`SpeechJobsTest`); here the pauses it would find are given.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class EditorAiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var graph: EditorTestGraph
    private lateinit var vm: EditorViewModel
    private lateinit var session: ProjectSession
    private val store by lazy { ModelStore(AiService.modelsDir(context)) }

    @Before fun setUp() {
        preloadClassesForNativeGraphics()
        store.list().forEach { store.remove(it.id) }
        graph = EditorTestGraph(context)
        vm = graph.viewModel(graph.sampleProject())
        compose.setContent { VeditTheme { EditorScreen({}, {}, {}, vm) } }
        waitFor { vm.load.value is EditorLoad.Ready && vm.missing.value.isNotEmpty() }
        session = (vm.load.value as EditorLoad.Ready).session
        val song = clips().single { it.mediaId == "s1" }.id
        assertTrue(vm.edit { t, _ -> ClipEdits.delete(t, setOf(song)) })
        compose.waitForIdle()
    }

    @After fun tearDown() {
        store.list().forEach { store.remove(it.id) }
        graph.close()
    }

    private fun clips(): List<Clip> = session.manifest.value.timeline.allClips().map { it.second }.toList()
    private fun video(): Clip = clips().single { it.kind == ClipKind.VIDEO }

    private fun tools(): List<String> = compose.onAllNodes(hasTestTag(TOOL_LABEL_TAG) and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)), useUnmergedTree = true)
        .fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text } }

    private fun tool(label: String) {
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag(BOTTOM_TOOLBAR_TAG)) and hasText(label)).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun model(id: String, task: AiTask, arch: String) {
        val files = listOf(AiModelFile("model", "$id.onnx", 2_000_000, "ab"))
        store.write(AiModelManifest(
            id = id, name = "Model $id", task = task, architecture = arch, files = files, sizeBytes = 2_000_000,
            checksum = ModelChecks.combinedChecksum(files), ramEstimateBytes = ModelChecks.ramEstimate(files), importedAtMs = 1, source = "$id.onnx",
        ))
    }

    @Test
    fun aiToolsShowOnlyWithTheirModels() {
        vm.actions.select(video().id)
        compose.waitForIdle()
        assertFalse(tools().any { it == CAPTIONS_TOOL || it == PAUSES_TOOL || it == NOISE_TOOL })

        model("vad", AiTask.VOICE_ACTIVITY, "silero")
        runBlocking { vm.ai.refresh() }
        compose.waitForIdle()
        assertTrue(PAUSES_TOOL in tools())
        // Captions need a recogniser as well.
        assertFalse(CAPTIONS_TOOL in tools())

        model("asr", AiTask.SPEECH_TO_TEXT, "whisper")
        model("dn", AiTask.SPEECH_ENHANCEMENT, "gtcrn")
        runBlocking { vm.ai.refresh() }
        compose.waitForIdle()
        assertTrue(tools().containsAll(listOf(CAPTIONS_TOOL, PAUSES_TOOL, NOISE_TOOL)))
        // Read aloud belongs to text, and needs a text-to-speech model.
        assertFalse(READ_ALOUD_TOOL in tools())

        // Remove background belongs to photos (AI-05) and videos (AI-06), and needs a segmentation model.
        assertFalse(REMOVE_BACKGROUND_TOOL in tools())
        model("seg", AiTask.IMAGE_SEGMENTATION, "selfie")
        runBlocking { vm.ai.refresh() }
        compose.waitForIdle()
        assertTrue(tools().toString(), REMOVE_BACKGROUND_TOOL in tools())
        vm.actions.select(clips().single { it.kind == ClipKind.IMAGE }.id)
        compose.waitForIdle()
        assertTrue(tools().toString(), REMOVE_BACKGROUND_TOOL in tools())
        assertFalse(CAPTIONS_TOOL in tools())
    }

    @Test
    fun captionsWithAMultilingualWhisperAskForTheLanguage() {
        model("vad", AiTask.VOICE_ACTIVITY, "silero")
        model("asr", AiTask.SPEECH_TO_TEXT, "whisper")
        runBlocking { vm.ai.refresh() }
        vm.actions.select(video().id)
        compose.waitForIdle()
        tool(CAPTIONS_TOOL)
        waitFor { vm.view.value.clipLevel == ClipLevel.CAPTIONS }
        compose.waitForIdle()
        assertTrue(tools().toString(), tools().containsAll(listOf("Auto", "Filipino", "English")))
        assertFalse(CAPTIONS_TOOL in tools())
    }

    @Test
    fun pausesAreSuggestedThenCutInOneEdit() {
        val v = video()
        val sound = clips().single { it.kind == ClipKind.AUDIO && it.linkId == v.linkId }
        vm.actions.select(v.id)
        // Speech at 1–3 s and 5–7 s of the 8 s video: pauses at the start, the middle and the end.
        vm.ai.pauses.value = PauseSuggestions(sound.id, listOf(SourceSpan(1_000_000, 3_000_000), SourceSpan(5_000_000, 7_000_000)), 0, 8_000_000)
        vm.visual.open(ClipLevel.PAUSES)
        compose.waitForIdle()
        assertTrue(tools().toString(), "Cut 3 (3.4 s)" in tools())
        tool("Over 1.0 s")
        assertTrue(tools().toString(), "Cut 1 (1.7 s)" in tools())
        tool("Over 0.7 s")
        val before = clips().size
        tool("Cut 3 (3.4 s)")
        val videos = clips().filter { it.kind == ClipKind.VIDEO }
        assertEquals(2, videos.size)
        assertTrue(clips().size > before)
        val kept = videos.sumOf { it.durationUs }
        assertTrue("kept $kept us", kotlin.math.abs(kept - 4_600_000) <= 80_000)
        assertEquals(null, vm.ai.pauses.value)
        assertEquals(null, vm.view.value.clipLevel)
        // One undo brings it all back.
        vm.undo()
        assertEquals(1, clips().count { it.kind == ClipKind.VIDEO })
    }
}
