package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI-01, AI-02: checksums, memory estimates and checks, files on disk, the default model per task. */
class ModelChecksTest {
    private val mb = 1024L * 1024
    private val gb = 1024 * mb

    private fun manifest(id: String, task: AiTask, at: Long, files: List<AiModelFile> = emptyList()) = AiModelManifest(
        id = id, name = id, task = task, architecture = "x", files = files, sizeBytes = files.sumOf { it.bytes },
        checksum = ModelChecks.combinedChecksum(files), ramEstimateBytes = ModelChecks.ramEstimate(files), importedAtMs = at, source = "$id.onnx",
    )

    @Test
    fun checksumDependsOnContentNotOrder() {
        val a = AiModelFile("model", "a.onnx", 10, "aa")
        val b = AiModelFile("tokens", "tokens.txt", 5, "bb")
        assertEquals(ModelChecks.combinedChecksum(listOf(a, b)), ModelChecks.combinedChecksum(listOf(b, a)))
        assertNotEquals(ModelChecks.combinedChecksum(listOf(a, b)), ModelChecks.combinedChecksum(listOf(a, b.copy(sha256 = "bc"))))
        assertEquals(64, ModelChecks.combinedChecksum(listOf(a)).length)
    }

    @Test
    fun ramEstimateCountsWeightsOnceAndAHalfPlusOverhead() {
        val files = listOf(AiModelFile("encoder", "e.onnx", 100 * mb, "1"), AiModelFile("tokens", "tokens.txt", 1 * mb, "2"))
        assertEquals(150 * mb + ModelChecks.RUNTIME_OVERHEAD, ModelChecks.ramEstimate(files))
    }

    @Test
    fun loadabilityUsesPhysicalRamAndWhatIsFree() {
        // 12 GB phone with 6 GB free: a 1 GB model fits.
        assertNull(ModelChecks.whyNotLoadable(1 * gb, 12 * gb, 6 * gb))
        // More than half the physical RAM: refused whatever is free.
        assertTrue(ModelChecks.whyNotLoadable(7 * gb, 12 * gb, 11 * gb)!!.contains("more than half"))
        // Not enough free right now.
        assertTrue(ModelChecks.whyNotLoadable(1 * gb, 12 * gb, 1 * gb)!!.contains("free right now"))
    }

    @Test
    fun fileProblemsNameMissingAndChangedFiles() {
        val m = manifest("m", AiTask.VOICE_ACTIVITY, 1, listOf(AiModelFile("model", "m.onnx", 100, "x"), AiModelFile("tokens", "t.txt", 5, "y")))
        assertEquals(emptyList<String>(), ModelChecks.fileProblems(m, mapOf("m.onnx" to 100L, "t.txt" to 5L)))
        val problems = ModelChecks.fileProblems(m, mapOf("m.onnx" to 99L, "t.txt" to null))
        assertEquals(2, problems.size)
        assertTrue(problems[0].contains("changed size"))
        assertTrue(problems[1].contains("missing"))
    }

    @Test
    fun defaultModelIsTheChosenOneElseTheNewest() {
        val old = manifest("old", AiTask.SPEECH_TO_TEXT, 1)
        val new = manifest("new", AiTask.SPEECH_TO_TEXT, 2)
        val vad = manifest("vad", AiTask.VOICE_ACTIVITY, 3)
        val all = listOf(old, new, vad)
        assertEquals("new", ModelChecks.defaultFor(AiTask.SPEECH_TO_TEXT, all, null)?.id)
        assertEquals("old", ModelChecks.defaultFor(AiTask.SPEECH_TO_TEXT, all, "old")?.id)
        // A chosen id that was removed falls back to the newest.
        assertEquals("new", ModelChecks.defaultFor(AiTask.SPEECH_TO_TEXT, all, "gone")?.id)
        assertNull(ModelChecks.defaultFor(AiTask.TEXT_TO_SPEECH, all, null))
        assertNotNull(ModelChecks.defaultFor(AiTask.VOICE_ACTIVITY, all, "old"))
    }

    @Test
    fun largeModelsAreTheOnesLoadedOneAtATime() {
        val small = manifest("vad", AiTask.VOICE_ACTIVITY, 1, listOf(AiModelFile("model", "v.onnx", 2 * mb, "1")))
        val big = manifest("asr", AiTask.SPEECH_TO_TEXT, 1, listOf(AiModelFile("encoder", "e.onnx", 200 * mb, "1")))
        assertTrue(!small.large)
        assertTrue(big.large)
        assertTrue(big.copy(ramMeasuredBytes = 10 * mb).large.not())
    }
}
