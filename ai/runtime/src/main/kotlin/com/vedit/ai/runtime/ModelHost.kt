package com.vedit.ai.runtime

import android.os.Debug
import android.os.SystemClock
import com.vedit.ai.speech.SherpaModels
import com.vedit.core.model.Formatting
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.Accelerator
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiRuntime
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.ModelLoadCheck
import com.vedit.core.project.ai.ModelStore
import java.io.File

/** The physical RAM of the phone and what is free now (ActivityManager.MemoryInfo; extended RAM is not counted). */
data class MemoryNow(val totalBytes: Long, val availableBytes: Long)

/** A model could not be loaded; [message] is the reason for the owner. */
class ModelLoadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Keeps loaded models in the AI engine's process (AI-02): at most one large model ([AiModelManifest.large]) and one
 * small one (a voice activity model next to a recognizer), so loading another large model unloads the first. Before
 * a load the files are checked and the memory it needs is compared with what is free; the first load of a model is
 * measured (time and the process's memory growth) and recorded in its manifest. A load that never finishes (the
 * native library ended the process) leaves its "didn't finish" note in the manifest for the owner to see.
 * Speech models load through sherpa-onnx; picture models through [loadVision] (MediaPipe, which needs a Context).
 */
class ModelHost(
    private val store: ModelStore,
    private val memory: () -> MemoryNow,
    private val clock: () -> Long = System::currentTimeMillis,
    private val loadVision: ((AiModelManifest, File) -> AutoCloseable)? = null,
) {
    /** A loaded model and the manifest it was loaded from. */
    private class Slot(val manifest: AiModelManifest, val model: AutoCloseable)

    private var large: Slot? = null
    private var small: Slot? = null
    @Volatile var busy = false

    /** The loaded model [m] (loading it if needed), for a job on the worker thread. */
    @Synchronized
    fun get(m: AiModelManifest, threads: Int): AutoCloseable {
        val slot = if (m.large) large else small
        if (slot != null && slot.manifest.id == m.id && slot.manifest.checksum == m.checksum && slot.manifest.accelerator == m.accelerator) return slot.model
        return load(m, threads, measure = m.lastCheck?.ok != true)
    }

    /**
     * Loads [m] fresh (unloading any copy first) and measures it: the time to load and the growth of this process's
     * memory (PSS). The result is written to the manifest and returned.
     */
    @Synchronized
    fun testLoad(m: AiModelManifest, threads: Int): ModelLoadCheck {
        unload(m.id)
        load(m, threads, measure = true)
        return store.read(m.id)?.lastCheck ?: throw ModelLoadException("The model was removed while it was being checked.")
    }

    private fun load(m: AiModelManifest, threads: Int, measure: Boolean): AutoCloseable {
        val vision = m.task.runtime == AiRuntime.MEDIAPIPE
        if (vision && loadVision == null) throw ModelLoadException("${m.task.label} models can't be loaded here.")
        val problems = store.fileProblems(m)
        if (problems.isNotEmpty()) throw ModelLoadException("The model's files are damaged: ${problems.joinToString("; ")}. Remove the model and import it again.")
        // Free the slot first, so the check below sees the memory this model would really have.
        if (m.large) large = large?.let { close(it); null } else small = small?.let { close(it); null }
        val mem = memory()
        ModelChecks.whyNotLoadable(m.ramNeededBytes, mem.totalBytes, mem.availableBytes)?.let { throw ModelLoadException(it) }
        if (measure) {
            store.update(m.id) { it.copy(lastCheck = ModelLoadCheck(clock(), ok = false, message = UNFINISHED)) }
        }
        val before = if (measure) { Runtime.getRuntime().gc(); Debug.getPss() * 1024 } else 0L
        val t0 = SystemClock.elapsedRealtime()
        val loaded = try {
            if (vision) loadVision!!(m, store.dir(m.id)) else SherpaModels.load(m, store.dir(m.id), threads)
        } catch (e: Throwable) {
            val why = e.message ?: e.javaClass.simpleName
            val reason = when {
                vision && m.accelerator == Accelerator.GPU -> "MediaPipe can't run it on the GPU: $why. Choose CPU for this model."
                vision -> "MediaPipe can't run it: $why."
                else -> "sherpa-onnx can't load it: $why. The files may be a different model type than detected (${m.architecture}), or from a newer sherpa-onnx."
            }
            store.update(m.id) { it.copy(lastCheck = ModelLoadCheck(clock(), ok = false, message = reason)) }
            VLog.w(TAG, "Load of ${m.name} failed", e)
            throw ModelLoadException(reason, e)
        }
        val loadMs = SystemClock.elapsedRealtime() - t0
        if (m.large) large = Slot(m, loaded) else small = Slot(m, loaded)
        if (measure) {
            val grown = (Debug.getPss() * 1024 - before).coerceAtLeast(0)
            val on = if (vision) " on the ${m.accelerator.label}" else ""
            val msg = "Loads$on in ${"%.1f".format(loadMs / 1000.0)} s and uses about ${Formatting.bytes(grown)} of memory (measured)."
            store.update(m.id) { it.copy(lastCheck = ModelLoadCheck(clock(), ok = true, message = msg, loadMs = loadMs), ramMeasuredBytes = grown.takeIf { g -> g > 0 }) }
            VLog.i(TAG, "${m.name}: $msg")
        }
        return loaded
    }

    /** Unloads model [id] if it is loaded. */
    @Synchronized
    fun unload(id: String) {
        if (large?.manifest?.id == id) large = large?.let { close(it); null }
        if (small?.manifest?.id == id) small = small?.let { close(it); null }
    }

    /** Unloads everything unless a job is using a model (memory pressure, the engine stopping). */
    @Synchronized
    fun unloadIfIdle(): Boolean {
        if (busy) return false
        large = large?.let { close(it); null }
        small = small?.let { close(it); null }
        return true
    }

    private fun close(s: Slot) {
        try { s.model.close() } catch (e: Throwable) { VLog.w(TAG, "Unloading ${s.manifest.name} failed", e) }
        VLog.i(TAG, "Unloaded ${s.manifest.name}")
    }

    companion object {
        private const val TAG = "ModelHost"
        const val UNFINISHED = "The last load didn't finish: the AI engine stopped while loading this model. Its files may not be the model they look like. Remove it and import the model's archive again."
    }
}
