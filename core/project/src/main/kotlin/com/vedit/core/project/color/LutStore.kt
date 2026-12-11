package com.vedit.core.project.color

import com.vedit.core.model.color.CubeLut
import com.vedit.core.model.color.LutFormatException
import com.vedit.core.project.AtomicFileWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/** One LUT of the library (COL-06): [id] is the start of the file's SHA-256, [name] the file name it was imported from. */
@Serializable
data class LutEntry(val id: String, val name: String, val size: Int)

/**
 * The app's LUT library (COL-06), in app storage outside every project, so a LUT imported once is offered everywhere.
 * Importing reads the owner's `.cube` file (never changes it), checks it fully ([CubeLut.parse]) and keeps a copy as
 * `<id>.cube`, written atomically; the same file imported twice is one entry. Adjust clips refer to LUTs by [LutEntry.id].
 * The index (`luts.json`) is rebuilt from the files if it can't be read.
 */
class LutStore(val dir: File) {
    private val _entries = MutableStateFlow<List<LutEntry>>(emptyList())
    val entries: StateFlow<List<LutEntry>> = _entries
    @Volatile private var loaded = false

    @Synchronized
    fun load(): List<LutEntry> {
        if (loaded) return _entries.value
        loaded = true
        val index = File(dir, INDEX)
        val listed = try {
            if (index.isFile) json.decodeFromString(ListSerializer(LutEntry.serializer()), index.readText()) else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        // Only entries whose file is there; files without an entry (a lost index) come back under their id.
        val present = listed.filter { File(dir, "${it.id}.cube").isFile }
        val orphans = dir.listFiles { f -> f.name.endsWith(".cube") && present.none { e -> "${e.id}.cube" == f.name } }.orEmpty().mapNotNull { f ->
            runCatching { LutEntry(f.name.removeSuffix(".cube"), f.name, CubeLut.parse(f.readText()).size) }.getOrNull()
        }
        _entries.value = present + orphans
        return _entries.value
    }

    /** The entry with [id], or null. */
    fun byId(id: String?): LutEntry? = id?.let { i -> load().firstOrNull { it.id == i } }

    /**
     * Imports the `.cube` file [name] with content [text]. Fails with [LutFormatException] (the reason to show) for a file
     * that can't be used, or an IOException when app storage can't be written.
     */
    @Synchronized
    fun import(name: String, text: String): LutEntry {
        val lut = CubeLut.parse(text)
        val bytes = text.toByteArray(Charsets.UTF_8)
        val id = MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        load().firstOrNull { it.id == id }?.let { return it }
        dir.mkdirs()
        AtomicFileWriter().write(File(dir, "$id.cube"), bytes)
        val entry = LutEntry(id, name.ifBlank { lut.title.ifBlank { "LUT" } }, lut.size)
        writeIndex(_entries.value + entry)
        return entry
    }

    /** Removes LUT [id] from the library. Clips that use it then report it missing; nothing else changes. */
    @Synchronized
    fun delete(id: String): Boolean = try {
        File(dir, "$id.cube").delete()
        writeIndex(load().filterNot { it.id == id })
        true
    } catch (e: Exception) {
        false
    }

    private fun writeIndex(list: List<LutEntry>) {
        dir.mkdirs()
        AtomicFileWriter().write(File(dir, INDEX), json.encodeToString(ListSerializer(LutEntry.serializer()), list).toByteArray(Charsets.UTF_8))
        _entries.value = list
    }

    companion object {
        const val DIR = "luts"
        const val INDEX = "luts.json"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** For callers that only need the reason: [LutFormatException] stays itself. */
        fun reasonOf(e: Throwable): String = when (e) {
            is LutFormatException -> e.message ?: "The file is not a usable .cube LUT."
            else -> "The LUT could not be saved: ${e.message ?: "app storage could not be written"}."
        }
    }
}
