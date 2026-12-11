package com.vedit.core.project.preset

import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.preset.EffectPreset
import com.vedit.core.model.preset.FxPresets
import com.vedit.core.model.preset.TransitionPreset
import com.vedit.core.model.transition.Transition
import com.vedit.core.project.AtomicFileWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The owner's effect and transition presets (FX-11), kept in app storage as `fx-presets.json`, outside every project,
 * so they are offered in all of them. Saved atomically (temporary file, sync, rename) so a crash never leaves half a
 * file. A file that can't be read is set aside as `fx-presets.json.bad`, never overwritten, and the lists start
 * empty. Presets of effects or transitions this version doesn't know stay in the file.
 */
class FxPresetStore(private val file: File) {
    private val _presets = MutableStateFlow(FxPresets())
    val presets: StateFlow<FxPresets> = _presets
    @Volatile private var loaded = false

    @Synchronized
    fun load(): FxPresets {
        if (loaded) return _presets.value
        loaded = true
        if (!file.isFile) return _presets.value
        _presets.value = try {
            json.decodeFromString(FxPresets.serializer(), file.readText())
        } catch (e: Exception) {
            file.renameTo(File(file.parentFile, "${file.name}.bad"))
            FxPresets()
        }
        return _presets.value
    }

    /** Saves an effect's settings as "<effect name> N"; returns the name, or null if the file could not be written. */
    @Synchronized
    fun addEffect(effectId: String, values: Map<String, Double>, lutId: String? = null): String? {
        val now = load()
        val base = EffectRegistry.byId(effectId)?.name ?: effectId
        val name = FxPresets.freshName(base, now.effects.map { it.name })
        return if (write(now.copy(effects = now.effects + EffectPreset(name, effectId, values, lutId)))) name else null
    }

    /** Saves a transition as "<kind name> N", without its clips; returns the name, or null if the file could not be written. */
    @Synchronized
    fun addTransition(transition: Transition): String? {
        val now = load()
        val base = transition.def?.name ?: transition.typeId
        val name = FxPresets.freshName(base, now.transitions.map { it.name })
        val kept = transition.copy(fromClipId = "", toClipId = "")
        return if (write(now.copy(transitions = now.transitions + TransitionPreset(name, kept)))) name else null
    }

    @Synchronized
    fun deleteEffect(name: String): Boolean = load().let { write(it.copy(effects = it.effects.filterNot { p -> p.name == name })) }

    @Synchronized
    fun deleteTransition(name: String): Boolean = load().let { write(it.copy(transitions = it.transitions.filterNot { p -> p.name == name })) }

    private fun write(p: FxPresets): Boolean = try {
        file.parentFile?.mkdirs()
        AtomicFileWriter().write(file, json.encodeToString(FxPresets.serializer(), p).toByteArray(Charsets.UTF_8))
        _presets.value = p
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val FILE_NAME = "fx-presets.json"
        /** Lenient on purpose: a preset saved by an older version still loads, with defaults for new fields. */
        private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    }
}
