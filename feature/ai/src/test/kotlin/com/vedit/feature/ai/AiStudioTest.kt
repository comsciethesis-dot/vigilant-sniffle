package com.vedit.feature.ai

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.ai.runtime.AiJobState
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiModelFile
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.ModelLoadCheck
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.ui.VeditTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** UI-08, AI-01: AI Studio lists models by task with their checks, and every button reaches its action. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class AiStudioTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = object : AiStudioActions {
        override fun pickFiles() { calls += "pick" }
        override fun cancel(jobId: String) { calls += "cancel $jobId" }
        override fun dismiss(jobId: String) { calls += "dismiss $jobId" }
        override fun testLoad(id: String) { calls += "test $id" }
        override fun verify(id: String) { calls += "verify $id" }
        override fun rename(id: String, name: String) { calls += "rename $id $name" }
        override fun remove(id: String) { calls += "remove $id" }
        override fun makeDefault(m: AiModelManifest) { calls += "default ${m.id}" }
    }

    private fun model(id: String, task: AiTask, arch: String, check: ModelLoadCheck? = null): AiModelManifest {
        val files = listOf(AiModelFile("model", "$id.onnx", 2_000_000, "ab"))
        return AiModelManifest(
            id = id, name = "Model $id", task = task, architecture = arch, files = files, sizeBytes = 2_000_000,
            checksum = ModelChecks.combinedChecksum(files), ramEstimateBytes = ModelChecks.ramEstimate(files), importedAtMs = 1, source = "$id.tar.bz2", lastCheck = check,
        )
    }

    @Test
    fun emptyStudioOffersImportAndNamesWhatIsSupported() {
        compose.setContent { VeditTheme { AiStudioContent(AiStudioState(loading = false), emptyList(), actions) } }
        compose.onNodeWithText("No models yet").assertExists()
        compose.onNodeWithText("Import model").performClick()
        assertEquals(listOf("pick"), calls)
    }

    @Test
    fun modelsAreListedByTaskWithTheirChecksAndActions() {
        val vad = model("vad", AiTask.VOICE_ACTIVITY, "silero", ModelLoadCheck(1, true, "Loads in 0.1 s and uses about 3.0 MB of memory (measured)."))
        val a = model("a", AiTask.SPEECH_TO_TEXT, "whisper", ModelLoadCheck(1, false, "sherpa-onnx can't load it: bad"))
        val b = model("b", AiTask.SPEECH_TO_TEXT, "transducer")
        val state = AiStudioState(
            models = listOf(ModelRow(vad, emptyList(), true, 0), ModelRow(a, listOf("a.onnx is missing"), true, 1), ModelRow(b, emptyList(), false, 1)),
            loading = false, usageBytes = 6_000_000, freeBytes = 1_000_000_000,
        )
        compose.setContent { VeditTheme { AiStudioContent(state, emptyList(), actions) } }
        compose.onNodeWithText("Voice activity").assertExists()
        compose.onNodeWithText("Speech to text").assertExists()
        compose.onNodeWithText("Loads in 0.1 s and uses about 3.0 MB of memory (measured).").assertExists()
        compose.onNodeWithText("sherpa-onnx can't load it: bad").performScrollTo().assertExists()
        compose.onNodeWithText("a.onnx is missing").performScrollTo().assertExists()
        compose.onNodeWithText("Use this one").performScrollTo().performClick()
        compose.onAllNodesWithText("Check it loads")[0].performClick()
        compose.onAllNodesWithText("Check files")[1].performScrollTo().performClick()
        compose.onAllNodesWithText("Remove")[2].performScrollTo().performClick()
        compose.onAllNodesWithText("Remove").let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        // Cards follow the task order: speech to text (a, b), then voice activity (vad).
        assertEquals(listOf("default b", "test a", "verify b", "remove vad"), calls)
    }

    @Test
    fun aRunningJobShowsProgressAndCancelAndLocksTheModelButtons() {
        val vad = model("vad", AiTask.VOICE_ACTIVITY, "silero")
        val job = AiJob.ImportModel("j1", emptyList(), ModelPrecision.SMALLER, 4)
        val running = AiJobState(job, AiJobState.Status.RUNNING, 0.4f, "Unpacking tokens.txt")
        val failed = AiJobState(AiJob.Verify("j2", "vad"), AiJobState.Status.FAILED, message = "vad.onnx doesn't match its checksum")
        compose.setContent { VeditTheme { AiStudioContent(AiStudioState(listOf(ModelRow(vad, emptyList(), true, 0)), false), listOf(running, failed), actions) } }
        compose.onNodeWithText("Unpacking tokens.txt").assertExists()
        compose.onNodeWithText("vad.onnx doesn't match its checksum").assertExists()
        compose.onNodeWithText("Import model").assertIsNotEnabled()
        compose.onNodeWithText("Check it loads").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Dismiss").performClick()
        assertEquals(listOf("cancel j1", "dismiss j2"), calls)
    }
}
