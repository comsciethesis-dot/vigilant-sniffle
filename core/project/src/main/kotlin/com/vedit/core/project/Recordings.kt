package com.vedit.core.project

import java.io.File

/**
 * Voiceovers recorded in the app (AUD-07) live in the project's own `recordings/` folder, so they are copied with
 * the project and travel in `.vedit` files (owner decision 2026-12-09, DECISIONS.md). Their media items point at the
 * file with a `file://` URI; when the project's folder changes (a duplicate, or an import under a new id) the URIs
 * are pointed at the copies in the new folder.
 */
object Recordings {
    /** True for a media URI that points into some project's recordings folder. */
    fun isRecording(uri: String): Boolean =
        uri.startsWith("file://") && "/${ProjectStore.RECORDINGS}/" in uri && "/projects/" in uri

    /** The file name of a recording's URI. */
    fun fileName(uri: String): String = uri.substringAfterLast('/')

    /** [m] with every recording's URI pointing into [dir]; unchanged if they already do. */
    fun relocate(m: ProjectManifest, dir: File): ProjectManifest {
        var changed = false
        val media = m.media.map { item ->
            if (!isRecording(item.uri)) return@map item
            val uri = "file://" + File(dir, fileName(item.uri)).absolutePath
            if (uri == item.uri) item else { changed = true; item.copy(uri = uri) }
        }
        return if (changed) m.copy(media = media) else m
    }
}
