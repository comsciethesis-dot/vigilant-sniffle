package com.vedit.feature.editor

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

/** The owner's favourite fonts and the fonts used most recently, newest first (TXT-15). */
data class FontLibraryState(val favorites: List<String> = emptyList(), val recent: List<String> = emptyList())

/**
 * Favourite and recently used fonts (TXT-15), kept in app storage as `font-library.json`, outside every project, so
 * they follow the owner across projects and sessions. Written like a project save (temporary file, sync, atomic
 * rename). A file that can't be read is set aside as `font-library.json.bad` and the lists start empty.
 */
class FontLibraryStore(private val file: File) {
    private val _state = MutableStateFlow(FontLibraryState())
    val state: StateFlow<FontLibraryState> = _state
    @Volatile private var loaded = false

    @Synchronized
    fun load(): FontLibraryState {
        if (loaded) return _state.value
        loaded = true
        if (!file.isFile) return _state.value
        _state.value = try {
            val o = Json.parseToJsonElement(file.readText()).jsonObject
            fun ids(key: String) = o[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            FontLibraryState(ids("favorites").distinct(), ids("recent").distinct().take(MAX_RECENT))
        } catch (e: Exception) {
            file.renameTo(File(file.parentFile, "${file.name}.bad"))
            FontLibraryState()
        }
        return _state.value
    }

    /** Adds [id] to the favourites, or takes it out; false if the file could not be written. */
    @Synchronized
    fun toggleFavorite(id: String): Boolean {
        val s = load()
        val favs = if (id in s.favorites) s.favorites - id else s.favorites + id
        return write(s.copy(favorites = favs))
    }

    /** Puts [id] first in the recent list (at most [MAX_RECENT]). */
    @Synchronized
    fun used(id: String): Boolean {
        val s = load()
        if (s.recent.firstOrNull() == id) return true
        return write(s.copy(recent = (listOf(id) + (s.recent - id)).take(MAX_RECENT)))
    }

    /** Forgets [id] everywhere (an imported font was deleted). */
    @Synchronized
    fun forget(id: String): Boolean {
        val s = load()
        if (id !in s.favorites && id !in s.recent) return true
        return write(FontLibraryState(s.favorites - id, s.recent - id))
    }

    private fun write(next: FontLibraryState): Boolean = try {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { out -> out.write(encode(next).toByteArray(Charsets.UTF_8)); out.flush(); out.fd.sync() }
        if (!tmp.renameTo(file)) throw java.io.IOException("rename failed")
        _state.value = next
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val FILE_NAME = "font-library.json"
        const val MAX_RECENT = 12

        private fun encode(s: FontLibraryState): String = JsonObject(mapOf(
            "favorites" to JsonArray(s.favorites.map(::JsonPrimitive)),
            "recent" to JsonArray(s.recent.map(::JsonPrimitive)),
        )).toString()
    }
}
