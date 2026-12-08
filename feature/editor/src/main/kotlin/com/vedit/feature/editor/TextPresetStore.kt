package com.vedit.feature.editor

import com.vedit.core.model.text.TextStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream

/** A look the owner saved from the Presets tab. */
data class SavedPreset(val name: String, val style: TextStyle)

/**
 * The owner's saved text styles (M3 Part B2), kept in app storage as `text-presets.json`, outside every
 * project, so they are offered in all projects. Written like a project save: temporary file, sync,
 * atomic rename, so a crash never leaves half a file. A file that can't be read is set aside as
 * `text-presets.json.bad` rather than overwritten, and the list starts empty.
 */
class TextPresetStore(private val file: File) {
    private val _presets = MutableStateFlow<List<SavedPreset>>(emptyList())
    val presets: StateFlow<List<SavedPreset>> = _presets
    @Volatile private var loaded = false

    @Synchronized
    fun load(): List<SavedPreset> {
        if (loaded) return _presets.value
        loaded = true
        if (!file.isFile) return _presets.value
        _presets.value = try {
            json.parseToJsonElement(file.readText()).jsonArray.map { e ->
                val o = e.jsonObject
                SavedPreset(o.getValue("name").jsonPrimitive.content, json.decodeFromJsonElement(TextStyle.serializer(), o.getValue("style")).clamped())
            }
        } catch (e: Exception) {
            file.renameTo(File(file.parentFile, "${file.name}.bad"))
            emptyList()
        }
        return _presets.value
    }

    /** Adds [style] as "My style N"; returns its name, or null if the file could not be written. */
    @Synchronized
    fun add(style: TextStyle): String? {
        val current = load()
        var n = current.size + 1
        while (current.any { it.name == "My style $n" }) n++
        val name = "My style $n"
        return if (write(current + SavedPreset(name, style))) name else null
    }

    @Synchronized
    fun delete(name: String): Boolean = write(load().filterNot { it.name == name })

    private fun write(list: List<SavedPreset>): Boolean = try {
        val text = json.encodeToString(JsonArray.serializer(), JsonArray(list.map { p ->
            JsonObject(mapOf("name" to JsonPrimitive(p.name), "style" to json.encodeToJsonElement(TextStyle.serializer(), p.style)))
        }))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.flush(); out.fd.sync() }
        if (!tmp.renameTo(file)) throw java.io.IOException("rename failed")
        _presets.value = list
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val FILE_NAME = "text-presets.json"
        /** Lenient on purpose: a style saved by an older version still loads, with defaults for new fields. */
        private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    }
}
