package com.vedit.ai.runtime

import android.os.Debug
import android.os.SystemClock
import com.vedit.ai.speech.LoadedModel
import com.vedit.ai.speech.SherpaModels
import com.vedit.core.model.Formatting
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.AiRuntime
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.ModelLoadCheck
import com.vedit.core.project.ai.ModelStore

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
 */
class ModelHost(
    private val store: ModelStore,
    private val memory: () -> MemoryNow,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var large: LoadedModel? = null
    private var small: LoadedModel? = null
    @Volatile var busy = false

    /** The loaded model [m] (loading it if needed), for a job on the worker thread. */
    @Synchronized
    fun get(m: AiModelManifest, threads: Int): LoadedModel {
        val slotModel = if (m.large) large else small
        if (slotModel != null && slotModel.manifest.id == m.id && slotModel.manifest.checksum == m.checksum) return slotModel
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

    private fun load(m: AiModelManifest, threads: Int, measure: Boolean): LoadedModel {
        if (m.task.runtime != AiRuntime.SHERPA_ONNX) throw ModelLoadException("${m.task.label} models can't be loaded by this version.")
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
            SherpaModels.load(m, store.dir(m.id), threads)
        } catch (e: Throwable) {
            val reason = "sherpa-onnx can't load it: ${e.message ?: e.javaClass.simpleName}. The files may be a different model type than detected (${m.architecture}), or from a newer sherpa-onnx."
            store.update(m.id) { it.copy(lastCheck = ModelLoadCheck(clock(), ok = false, message = reason)) }
            VLog.w(TAG, "Load of ${m.name} failed", e)
            throw ModelLoadException(reason, e)
        }
        val loadMs = SystemClock.elapsedRealtime() - t0
        if (m.large) large = loaded else small = loaded
        if (measure) {
            val grown = (Debug.getPss() * 1024 - before).coerceAtLeast(0)
            val msg = "Loads in ${"%.1f".format(loadMs / 1000.0)} s and uses about ${Formatting.bytes(grown)} of memory (measured)."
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

    private fun close(m: LoadedModel) {
        try { m.close() } catch (e: Throwable) { VLog.w(TAG, "Unloading ${m.manifest.name} failed", e) }
        VLog.i(TAG, "Unloaded ${m.manifest.name}")
    }

    companion object {
        private const val TAG = "ModelHost"
        const val UNFINISHED = "The last load didn't finish: the AI engine stopped while loading this model. Its files may not be the model they look like. Remove it and import the model's archive again."
    }
}
