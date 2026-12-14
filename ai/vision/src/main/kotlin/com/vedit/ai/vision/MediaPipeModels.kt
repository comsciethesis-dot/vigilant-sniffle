package com.vedit.ai.vision

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.vedit.core.model.ai.Accelerator
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiRuntime
import com.vedit.core.model.ai.AiTask
import com.vedit.core.model.ai.DetectedBox
import com.vedit.core.model.ai.ModelRoles
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** A picture model loaded in the AI engine; [close] frees it. */
sealed class LoadedVision(val manifest: AiModelManifest, val accelerator: Accelerator) : AutoCloseable {
    class Segmenter(manifest: AiModelManifest, accelerator: Accelerator, val segmenter: ImageSegmenter) : LoadedVision(manifest, accelerator) {
        /** The model's own class names ("background", "person", "selfie"...), from its metadata. */
        val labels: List<String> = runCatching { segmenter.labels }.getOrDefault(emptyList())
        override fun close() = segmenter.close()
    }
    class Faces(manifest: AiModelManifest, accelerator: Accelerator, val detector: FaceDetector) : LoadedVision(manifest, accelerator) {
        override fun close() = detector.close()
    }
    class Objects(manifest: AiModelManifest, accelerator: Accelerator, val detector: ObjectDetector) : LoadedVision(manifest, accelerator) {
        override fun close() = detector.close()
    }

    /**
     * FX-16: a Pose Landmarker in video mode, which follows the person from frame to frame (steadier and more accurate
     * than looking at each frame alone). Video mode needs ever-growing timestamps, so [restart] makes a fresh one for
     * each video: tracking never carries over from another clip.
     */
    class Pose(manifest: AiModelManifest, accelerator: Accelerator, private val make: () -> PoseLandmarker) : LoadedVision(manifest, accelerator) {
        var landmarker: PoseLandmarker = make(); private set
        private var lastMs = -1L

        fun restart() {
            landmarker.close()
            landmarker = make()
            lastMs = -1L
        }

        /** A timestamp for the next frame, [elapsedMs] after the first of this video, always after the last one. */
        fun stamp(elapsedMs: Long): Long = maxOf(lastMs + 1, elapsedMs).also { lastMs = it }

        override fun close() = landmarker.close()
    }
}

/**
 * Loads MediaPipe Tasks picture models from their imported `.tflite` file and runs them on still pictures (AI-05,
 * AI-07). The accelerator is the model's own choice ([AiModelManifest.accelerator], AI-09): MediaPipe reports a GPU
 * it can't use as an exception when the model is created or first run, so a failed GPU load is a real answer, never a
 * silent fallback ([selfTest] runs the model once right after loading).
 */
object MediaPipeModels {

    fun load(context: Context, m: AiModelManifest, dir: File): LoadedVision {
        require(m.task.runtime == AiRuntime.MEDIAPIPE) { "${m.name} is not a MediaPipe model" }
        val path = m.file(ModelRoles.MODEL)?.path ?: throw IllegalArgumentException("${m.name} has no model file")
        val buffer = RandomAccessFile(File(dir, path), "r").use { raf -> raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()) }
        val base = BaseOptions.builder().setModelAssetBuffer(buffer)
            .setDelegate(if (m.accelerator == Accelerator.GPU) Delegate.GPU else Delegate.CPU).build()
        val loaded = when (m.task) {
            AiTask.IMAGE_SEGMENTATION -> LoadedVision.Segmenter(m, m.accelerator, ImageSegmenter.createFromOptions(context,
                ImageSegmenter.ImageSegmenterOptions.builder().setBaseOptions(base).setRunningMode(RunningMode.IMAGE)
                    .setOutputConfidenceMasks(true).setOutputCategoryMask(false).build()))
            AiTask.FACE_DETECTION -> LoadedVision.Faces(m, m.accelerator, FaceDetector.createFromOptions(context,
                FaceDetector.FaceDetectorOptions.builder().setBaseOptions(base).setRunningMode(RunningMode.IMAGE).setMinDetectionConfidence(0.5f).build()))
            AiTask.OBJECT_DETECTION -> LoadedVision.Objects(m, m.accelerator, ObjectDetector.createFromOptions(context,
                ObjectDetector.ObjectDetectorOptions.builder().setBaseOptions(base).setRunningMode(RunningMode.IMAGE).setScoreThreshold(0.3f).setMaxResults(25).build()))
            AiTask.POSE_LANDMARKS -> LoadedVision.Pose(m, m.accelerator) {
                PoseLandmarker.createFromOptions(context,
                    PoseLandmarker.PoseLandmarkerOptions.builder().setBaseOptions(base).setRunningMode(RunningMode.VIDEO).setNumPoses(1)
                        .setMinPoseDetectionConfidence(0.5f).setMinPosePresenceConfidence(0.5f).setMinTrackingConfidence(0.5f)
                        .setOutputSegmentationMasks(false).build())
            }
            else -> throw IllegalArgumentException("${m.task.label} is not a picture task")
        }
        try {
            selfTest(loaded)
        } catch (e: Throwable) {
            loaded.close()
            throw e
        }
        return loaded
    }

    /** Runs the model once on a small grey picture, so a delegate that can't run it fails now, not mid-job. */
    fun selfTest(model: LoadedVision) {
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF808080.toInt()) }
        try {
            when (model) {
                is LoadedVision.Segmenter -> subjectAlpha(model, b)
                is LoadedVision.Pose -> { pose(model, b, 0); model.restart() }
                else -> detect(model, b)
            }
        } finally {
            b.recycle()
        }
    }

    /**
     * How much each pixel of [picture] belongs to the subject, 0..1, row by row (`width × height`). The share is one
     * minus the "background" class where the model has one (multi-class and DeepLab models), else the model's only
     * class (the selfie segmenter's "person").
     */
    fun subjectAlpha(model: LoadedVision.Segmenter, picture: Bitmap): FloatArray {
        val result = model.segmenter.segment(BitmapImageBuilder(picture).build())
        val masks = result.confidenceMasks().orElse(null) ?: throw IllegalStateException("${model.manifest.name} returned no mask.")
        try {
            val bg = model.labels.indexOfFirst { it.equals("background", ignoreCase = true) }
            val idx = if (bg >= 0) bg else 0
            val mask = masks.getOrNull(idx) ?: throw IllegalStateException("${model.manifest.name} returned no mask for class $idx.")
            val w = mask.width
            val h = mask.height
            if (w != picture.width || h != picture.height) throw IllegalStateException("The mask is ${w}×$h, the picture ${picture.width}×${picture.height}.")
            val floats = ByteBufferExtractor.extract(mask).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val out = FloatArray(w * h)
            floats.get(out)
            if (bg >= 0 || masks.size > 1) for (i in out.indices) out[i] = 1f - out[i]
            for (i in out.indices) out[i] = out[i].coerceIn(0f, 1f)
            return out
        } finally {
            masks.forEach { it.close() }
        }
    }

    /** Faces or objects in [picture], as shares of its size, best first. */
    fun detect(model: LoadedVision, picture: Bitmap): List<DetectedBox> {
        val image = BitmapImageBuilder(picture).build()
        val found = when (model) {
            is LoadedVision.Faces -> model.detector.detect(image).detections()
            is LoadedVision.Objects -> model.detector.detect(image).detections()
            is LoadedVision.Segmenter -> throw IllegalArgumentException("A segmentation model doesn't detect boxes.")
            is LoadedVision.Pose -> throw IllegalArgumentException("A pose model doesn't detect boxes.")
        }
        val w = picture.width.toFloat()
        val h = picture.height.toFloat()
        return found.map { d ->
            val r = d.boundingBox()
            val c = d.categories().maxByOrNull { it.score() }
            val label = c?.displayName()?.takeIf { it.isNotBlank() } ?: c?.categoryName()?.takeIf { it.isNotBlank() } ?: if (model is LoadedVision.Faces) "face" else "object"
            DetectedBox((r.left / w).coerceIn(0f, 1f), (r.top / h).coerceIn(0f, 1f), (r.right / w).coerceIn(0f, 1f), (r.bottom / h).coerceIn(0f, 1f), label, c?.score() ?: 0f)
        }.sortedByDescending { it.score }
    }

    /**
     * FX-16: the person's 33 body points in [picture], a frame [elapsedMs] into the video: `33 × (x, y, visibility)`, x and
     * y as fractions of the picture, or null when nobody is found.
     */
    fun pose(model: LoadedVision.Pose, picture: Bitmap, elapsedMs: Long): FloatArray? {
        val result = model.landmarker.detectForVideo(BitmapImageBuilder(picture).build(), model.stamp(elapsedMs))
        val person = result.landmarks().firstOrNull() ?: return null
        if (person.size < 33) return null
        val out = FloatArray(33 * 3)
        for (k in 0 until 33) {
            val p = person[k]
            out[k * 3] = p.x()
            out[k * 3 + 1] = p.y()
            out[k * 3 + 2] = p.visibility().orElse(1f)
        }
        return out
    }
}
