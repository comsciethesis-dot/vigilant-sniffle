package com.vedit.core.model.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** AI-01 for picture models: a `.tflite` file's kind comes from its own metadata, whatever it is called. */
class VisionModelsTest {
    private fun bytes(marker: String, at: Int, size: Int = 200_000): ByteArray {
        val b = ByteArray(size) { (it * 31 % 251).toByte() }
        marker.toByteArray().copyInto(b, at)
        return b
    }

    @Test
    fun theMetadataSaysWhatTheModelIs() {
        // Markers anywhere, including across the reader's 64 KiB pieces.
        assertEquals(TfliteKind.SEGMENTER, VisionModels.sniff(ByteArrayInputStream(bytes("SEGMENTER_METADATA", 780))))
        assertEquals(TfliteKind.OBJECT_DETECTOR, VisionModels.sniff(ByteArrayInputStream(bytes("DETECTOR_METADATA", 65_536 - 7))))
        assertEquals(TfliteKind.FACE_DETECTOR, VisionModels.sniff(ByteArrayInputStream(bytes("Short Range Face Detection", 1_128))))
        assertEquals(TfliteKind.UNKNOWN, VisionModels.sniff(ByteArrayInputStream(ByteArray(100_000))))
    }

    @Test
    fun picturesModelsAreFoundByKind() {
        fun d(path: String, kind: TfliteKind, source: String = path) = ModelDetector.detect(listOf(ImportedFile(path, 1000, kind), ImportedFile("notes.md", 5)), source, ModelPrecision.SMALLER)
        val seg = d("selfie_segmenter.tflite", TfliteKind.SEGMENTER) as Detection.Found
        assertEquals(AiTask.IMAGE_SEGMENTATION, seg.task)
        assertEquals("selfie", seg.architecture)
        assertEquals(listOf(ModelRoles.MODEL to "selfie_segmenter.tflite"), seg.roles)
        // Renamed by the owner: still recognised by its content.
        val renamed = d("my model.tflite", TfliteKind.OBJECT_DETECTOR) as Detection.Found
        assertEquals(AiTask.OBJECT_DETECTION, renamed.task)
        assertEquals(AiTask.FACE_DETECTION, (d("blaze_face_short_range.tflite", TfliteKind.FACE_DETECTOR) as Detection.Found).task)
        assertEquals("selfie_multiclass", (d("selfie_multiclass_256x256.tflite", TfliteKind.SEGMENTER) as Detection.Found).architecture)
        assertTrue(d("x.tflite", TfliteKind.UNKNOWN) is Detection.NotRecognised)
        val two = ModelDetector.detect(listOf(ImportedFile("a.tflite", 1, TfliteKind.SEGMENTER), ImportedFile("b.tflite", 1, TfliteKind.SEGMENTER)), "x.zip", ModelPrecision.SMALLER)
        assertTrue(two is Detection.NotRecognised)
        assertTrue(ModelDetector.detect(listOf(ImportedFile("m.task", 1)), "m.task", ModelPrecision.SMALLER) is Detection.NotRecognised)
    }

    /** FX-16: a Pose Landmarker `.task` bundle is recognised by its entries and kept whole. */
    @Test
    fun poseBundlesAreFoundByTheirEntries() {
        assertEquals(TfliteKind.POSE_BUNDLE, VisionModels.sniffTask(listOf("pose_detector.tflite", "pose_landmarks_detector.tflite")))
        assertEquals(TfliteKind.UNKNOWN, VisionModels.sniffTask(listOf("hand_detector.tflite", "hand_landmarks_detector.tflite")))
        val heavy = ModelDetector.detect(listOf(ImportedFile("pose_landmarker_heavy.task", 30_664_242, TfliteKind.POSE_BUNDLE)), "pose_landmarker_heavy.task", ModelPrecision.SMALLER) as Detection.Found
        assertEquals(AiTask.POSE_LANDMARKS, heavy.task)
        assertEquals("pose_heavy", heavy.architecture)
        assertEquals(listOf(ModelRoles.MODEL to "pose_landmarker_heavy.task"), heavy.roles)
        val renamed = ModelDetector.detect(listOf(ImportedFile("body.task", 5, TfliteKind.POSE_BUNDLE)), "body.task", ModelPrecision.SMALLER) as Detection.Found
        assertEquals("pose_landmarker", renamed.architecture)
        val other = ModelDetector.detect(listOf(ImportedFile("hand_landmarker.task", 5, TfliteKind.UNKNOWN)), "hand_landmarker.task", ModelPrecision.SMALLER)
        assertTrue(other is Detection.NotRecognised && "Pose Landmarker" in other.reason)
    }
}
