package com.vedit.core.model.ai

import com.vedit.core.model.Formatting
import java.security.MessageDigest

/** Pure checks on imported models (AI-01, AI-02): checksums, memory estimates, whether a model fits, files on disk. */
object ModelChecks {
    /** Fixed cost of a loaded model beyond its weights (runtime, buffers), in bytes. */
    const val RUNTIME_OVERHEAD = 32L * 1024 * 1024
    /** A model may use at most this share of the phone's physical RAM. */
    const val MAX_SHARE_OF_RAM = 0.5
    /** Memory left free for the rest of the phone when a model is loaded. */
    const val KEEP_FREE = 512L * 1024 * 1024

    /** The checksum of a whole model: SHA-256 over "path:sha256" lines of its files in path order. */
    fun combinedChecksum(files: List<AiModelFile>): String {
        val md = MessageDigest.getInstance("SHA-256")
        files.sortedBy { it.path }.forEach { md.update("${it.path}:${it.sha256}\n".toByteArray()) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Memory a model is expected to need while loaded, before it has been measured: its weight files once and a
     * half (the runtime keeps a copy while it prepares them), plus a fixed overhead. Replaced by the measurement
     * after the first load.
     */
    fun ramEstimate(files: List<AiModelFile>): Long {
        val weights = files.filter { it.path.lowercase().let { p -> p.endsWith(".onnx") || p.endsWith(".weights") || p.endsWith(".tflite") || p.endsWith(".bin") || p.endsWith(".task") } }.sumOf { it.bytes }
        return weights + weights / 2 + RUNTIME_OVERHEAD
    }

    /**
     * Why [needBytes] can't be loaded now, or null when it fits: never more than half of [totalRamBytes] (physical
     * RAM, extended RAM not counted), and [KEEP_FREE] must stay free of [availableBytes].
     */
    fun whyNotLoadable(needBytes: Long, totalRamBytes: Long, availableBytes: Long): String? {
        if (totalRamBytes > 0 && needBytes > totalRamBytes * MAX_SHARE_OF_RAM) {
            return "This model needs about ${Formatting.bytes(needBytes)} of memory, more than half of this phone's ${Formatting.bytes(totalRamBytes)}. Use a smaller model."
        }
        if (availableBytes > 0 && needBytes > availableBytes - KEEP_FREE) {
            return "This model needs about ${Formatting.bytes(needBytes)} of memory and only ${Formatting.bytes(availableBytes)} is free right now. Close other apps and try again."
        }
        return null
    }

    /**
     * Problems with a model's files on disk: [sizes] maps each manifest path to its size on disk, or null when it is
     * missing. Empty when every file is there with its recorded size (the checksum is checked by Verify).
     */
    fun fileProblems(manifest: AiModelManifest, sizes: Map<String, Long?>): List<String> = manifest.files.mapNotNull { f ->
        val size = sizes[f.path]
        when {
            size == null -> "${f.path} is missing"
            size != f.bytes -> "${f.path} changed size (${Formatting.bytes(f.bytes)} imported, ${Formatting.bytes(size)} now)"
            else -> null
        }
    }

    /** The default model for [task] among [models]: the chosen [preferredId] when it is there, else the newest. */
    fun defaultFor(task: AiTask, models: List<AiModelManifest>, preferredId: String?): AiModelManifest? {
        val forTask = models.filter { it.task == task }
        return forTask.firstOrNull { it.id == preferredId } ?: forTask.maxByOrNull { it.importedAtMs }
    }
}
