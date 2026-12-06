package com.vedit.core.project

import java.io.File

/**
 * Unclean-shutdown detection (PRJ-15). A marker file exists while a project is open and the app is
 * in the foreground. It is removed once the project is closed or the app is stopped after a
 * successful save. A marker found at launch means the app died while that project was open.
 */
class SessionMarkers(root: File) {
    private val dir = File(root, "session").apply { mkdirs() }

    fun markOpen(projectId: String) {
        File(dir, PREFIX + projectId).writeText(System.currentTimeMillis().toString())
    }

    fun markClosed(projectId: String) {
        File(dir, PREFIX + projectId).delete()
    }

    /** Project ids whose markers survived the previous run. Call once at launch, before any [markOpen]. */
    fun takeUncleanProjects(): List<String> {
        val files = dir.listFiles()?.filter { it.name.startsWith(PREFIX) }.orEmpty()
        val ids = files.map { it.name.removePrefix(PREFIX) }
        files.forEach { it.delete() }
        return ids.sorted()
    }

    private companion object {
        const val PREFIX = "open-"
    }
}

/** The newest save of a project that can be opened: its manifest, or a backup if that is damaged. */
data class NewestValidSave(val manifest: ProjectManifest, val savedAtMs: Long, val backupFileName: String?)

fun ProjectStore.newestValidSave(id: String): NewestValidSave? {
    val candidates = buildList {
        val main = manifestFile(id)
        if (main.isFile) add(main to null)
        backupFilesNewestFirst(id).forEach { add(it to it.name) }
    }
    for ((file, backupName) in candidates) {
        val manifest = try {
            codec.decode(file.readBytes())
        } catch (_: Exception) {
            continue
        }
        if (manifest.id != id) continue
        return NewestValidSave(manifest, file.lastModified(), backupName)
    }
    return null
}
