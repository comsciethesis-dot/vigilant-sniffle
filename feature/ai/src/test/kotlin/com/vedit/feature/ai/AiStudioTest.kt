package com.vedit.feature.ai

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.ai.runtime.AiJobState
import android.graphics.Bitmap
import com.vedit.core.model.ai.Accelerator
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.DetectedBox
import com.vedit.core.model.ai.Detections
import com.vedit.core.model.ai.AiModelFile
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.ModelLoadCheck
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.ui.VeditTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isRoot
import com.vedit.core.ui.A11yAudit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
        override fun setAccelerator(id: String, accelerator: Accelerator) { calls += "runs $id ${accelerator.label}" }
        override fun tryOnPhoto(id: String) { calls += "try $id" }
        override fun closeTrial() { calls += "close" }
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

    @Test
    fun pictureModelsOfferCpuOrGpuAndDetectorsCanBeTriedOnAPhoto() {
        val seg = model("seg", AiTask.IMAGE_SEGMENTATION, "selfie")
        val faces = model("faces", AiTask.FACE_DETECTION, "blaze_face")
        val trial = DetectionTrial(
            Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888),
            Detections(listOf(DetectedBox(0.1f, 0.1f, 0.5f, 0.6f, "Face", 0.93f)), 40, 30, "Model faces"),
        )
        val state = AiStudioState(listOf(ModelRow(seg, emptyList(), true, 0), ModelRow(faces, emptyList(), true, 0)), false, trial = trial)
        compose.setContent { VeditTheme { AiStudioContent(state, emptyList(), actions) } }
        compose.onNodeWithText("Model faces: 1 found").assertExists()
        compose.onNodeWithText("Face 93%").assertExists()
        compose.onNodeWithText("Close").performClick()
        // Only the detector offers a trial; both picture models offer CPU and GPU.
        assertEquals(1, compose.onAllNodesWithText("Try on a photo").fetchSemanticsNodes().size)
        compose.onAllNodesWithText("GPU")[0].performScrollTo().performClick()
        compose.onNodeWithText("Try on a photo").performScrollTo().performClick()
        assertEquals(listOf("close", "runs seg GPU", "try faces"), calls)
    }

    /** UI-09: the accessibility audit ([A11yAudit]) over an empty studio, models with checks, a running job and a trial. */
    private fun auditStudio(scale: String) {
        val problems = linkedSetOf<String>()
        val vad = model("vad", AiTask.VOICE_ACTIVITY, "silero", ModelLoadCheck(1, true, "Loads in 0.1 s and uses about 3.0 MB of memory (measured)."))
        val a = model("a", AiTask.SPEECH_TO_TEXT, "whisper", ModelLoadCheck(1, false, "sherpa-onnx can't load it: bad"))
        val faces = model("faces", AiTask.FACE_DETECTION, "blaze_face")
        val trial = DetectionTrial(
            Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888),
            Detections(listOf(DetectedBox(0.1f, 0.1f, 0.5f, 0.6f, "Face", 0.93f)), 40, 30, "Model faces"),
        )
        val running = AiJobState(AiJob.ImportModel("j1", emptyList(), ModelPrecision.SMALLER, 4), AiJobState.Status.RUNNING, 0.4f, "Unpacking tokens.txt")
        val failed = AiJobState(AiJob.Verify("j2", "vad"), AiJobState.Status.FAILED, message = "vad.onnx doesn't match its checksum")
        val full = AiStudioState(
            models = listOf(ModelRow(vad, emptyList(), true, 0), ModelRow(a, listOf("a.onnx is missing"), true, 1), ModelRow(faces, emptyList(), true, 0)),
            loading = false, usageBytes = 6_000_000, freeBytes = 1_000_000_000,
        )
        var state by mutableStateOf(AiStudioState(loading = false) to emptyList<AiJobState>())
        compose.setContent { VeditTheme { AiStudioContent(state.first, state.second, actions) } }
        for ((where, s) in listOf("empty" to (AiStudioState(loading = false) to emptyList<AiJobState>()), "models" to (full to listOf(running, failed)), "trial" to (full.copy(trial = trial) to emptyList<AiJobState>()))) {
            state = s
            compose.waitForIdle()
            for (r in compose.onAllNodes(isRoot()).fetchSemanticsNodes()) A11yAudit.problems(r, compose.density).forEach { problems += "$where $scale — $it" }
        }
        assertEquals("accessibility problems:\n" + problems.joinToString("\n"), emptyList<String>(), problems.toList())
    }

    // Native graphics, so text is measured with real fonts (the audit checks text fits).
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun studioPassesTheAccessibilityAudit() { preloadNio(); auditStudio("100%") }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(fontScale = 2f)
    fun studioPassesTheAccessibilityAuditAtTheLargestFontSize() { preloadNio(); auditStudio("200%") }

    private fun preloadNio() =
        listOf("Buffer", "ByteBuffer", "ShortBuffer", "CharBuffer", "IntBuffer", "LongBuffer", "FloatBuffer", "DoubleBuffer").forEach { Class.forName("java.nio.$it") }
}
