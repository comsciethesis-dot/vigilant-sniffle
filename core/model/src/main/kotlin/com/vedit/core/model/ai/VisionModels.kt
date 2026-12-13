package com.vedit.core.model.ai

import java.io.InputStream

/** What a TensorFlow Lite file says it is, from the metadata MediaPipe's model makers write into it. */
enum class TfliteKind { SEGMENTER, OBJECT_DETECTOR, FACE_DETECTOR, POSE_BUNDLE, UNKNOWN }

/**
 * Picture models (Milestone 7 Part C, AI-05, AI-07): MediaPipe Tasks `.tflite` files. Unlike sherpa-onnx archives,
 * these are single files that owners rename freely, so the kind is read from the file itself: MediaPipe's image
 * segmenters carry `SEGMENTER_METADATA`, its object detectors `DETECTOR_METADATA`, and its BlazeFace detectors name
 * themselves "Face Detection". Pure.
 */
object VisionModels {
    private val MARKERS = listOf(
        "SEGMENTER_METADATA" to TfliteKind.SEGMENTER,
        "DETECTOR_METADATA" to TfliteKind.OBJECT_DETECTOR,
        "Face Detection" to TfliteKind.FACE_DETECTOR,
        "facedetector" to TfliteKind.FACE_DETECTOR,
    ).map { (s, k) -> s.toByteArray(Charsets.US_ASCII) to k }

    /** Reads [input] to its end looking for the markers above; the first found decides. */
    fun sniff(input: InputStream): TfliteKind {
        val overlap = MARKERS.maxOf { it.first.size }
        val buf = ByteArray(1 shl 16)
        var keep = 0
        val found = HashSet<TfliteKind>()
        while (true) {
            val n = input.read(buf, keep, buf.size - keep)
            if (n <= 0) break
            val len = keep + n
            for ((m, k) in MARKERS) if (indexOf(buf, len, m)) found += k
            keep = minOf(overlap, len)
            System.arraycopy(buf, len - keep, buf, 0, keep)
        }
        return when {
            TfliteKind.SEGMENTER in found -> TfliteKind.SEGMENTER
            TfliteKind.OBJECT_DETECTOR in found -> TfliteKind.OBJECT_DETECTOR
            TfliteKind.FACE_DETECTOR in found -> TfliteKind.FACE_DETECTOR
            else -> TfliteKind.UNKNOWN
        }
    }

    /**
     * FX-16: what a MediaPipe `.task` bundle (a zip of `.tflite` files) holds, from its entry names. The Pose Landmarker
     * bundles hold `pose_detector.tflite` and `pose_landmarks_detector.tflite`; MediaPipe needs the bundle whole.
     */
    fun sniffTask(entries: List<String>): TfliteKind {
        val names = entries.map { it.substringAfterLast('/').lowercase() }.toSet()
        return if ("pose_detector.tflite" in names && "pose_landmarks_detector.tflite" in names) TfliteKind.POSE_BUNDLE else TfliteKind.UNKNOWN
    }

    /** FX-16: a Pose Landmarker bundle in [tasks] (the `.task` files of an import), or why it can't be used. */
    fun detectTask(all: List<ImportedFile>, tasks: List<ImportedFile>, sourceName: String): Detection {
        val pose = tasks.filter { it.kind == TfliteKind.POSE_BUNDLE }
        if (pose.size > 1) return Detection.NotRecognised("There are several pose models (${pose.joinToString { it.path.substringAfterLast('/') }}); import one at a time.")
        val f = pose.singleOrNull() ?: return Detection.NotRecognised(
            "This MediaPipe .task bundle isn't one this app runs. Supported bundles: Pose Landmarker (pose_landmarker_lite, _full or _heavy.task). " +
                "For other picture models, import the model's .tflite file (MediaPipe's model pages offer it).",
        )
        val hay = (sourceName + "\n" + f.path).lowercase()
        val arch = when {
            "heavy" in hay -> "pose_heavy"
            "full" in hay -> "pose_full"
            "lite" in hay -> "pose_lite"
            else -> "pose_landmarker"
        }
        return Detection.Found(AiTask.POSE_LANDMARKS, arch, listOf(ModelRoles.MODEL to f.path), all.map { it.path }.filter { it != f.path }.sorted())
    }

    private fun indexOf(buf: ByteArray, len: Int, m: ByteArray): Boolean {
        outer@ for (i in 0..len - m.size) {
            for (j in m.indices) if (buf[i + j] != m[j]) continue@outer
            return true
        }
        return false
    }

    /** The model in [tflite] (one or more `.tflite` files of an import), or why it can't be used. */
    fun detect(all: List<ImportedFile>, tflite: List<ImportedFile>, sourceName: String): Detection {
        if (tflite.size != 1) {
            return Detection.NotRecognised("There are several .tflite files (${tflite.joinToString { it.path.substringAfterLast('/') }}); import one picture model at a time.")
        }
        val f = tflite.single()
        val hay = (sourceName + "\n" + f.path).lowercase()
        val (task, arch) = when (f.kind) {
            TfliteKind.SEGMENTER -> AiTask.IMAGE_SEGMENTATION to when {
                "multiclass" in hay -> "selfie_multiclass"
                "selfie" in hay -> "selfie"
                "deeplab" in hay -> "deeplab"
                "hair" in hay -> "hair"
                else -> "segmenter"
            }
            TfliteKind.OBJECT_DETECTOR -> AiTask.OBJECT_DETECTION to if ("efficientdet" in hay) "efficientdet" else "object_detector"
            TfliteKind.FACE_DETECTOR -> AiTask.FACE_DETECTION to "blaze_face"
            else -> return Detection.NotRecognised(
                "This .tflite file has no MediaPipe metadata saying what it does. Supported: MediaPipe image segmenters (Selfie segmenter, " +
                    "Selfie multiclass, DeepLab v3), object detectors (EfficientDet-Lite) and face detectors (BlazeFace), as downloaded from MediaPipe's model pages.",
            )
        }
        val kept = listOf(ModelRoles.MODEL to f.path)
        return Detection.Found(task, arch, kept, all.map { it.path }.filter { it != f.path }.sorted())
    }
}

/** A box found in a picture (AI-07): left, top, right, bottom as shares (0..1) of its width and height. */
@kotlinx.serialization.Serializable
data class DetectedBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val label: String, val score: Float)

/** What [AiJob.Detect] found, and the picture's size in pixels as it was read. */
@kotlinx.serialization.Serializable
data class Detections(val boxes: List<DetectedBox>, val width: Int, val height: Int, val modelName: String)
