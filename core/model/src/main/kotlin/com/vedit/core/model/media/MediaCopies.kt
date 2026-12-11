package com.vedit.core.model.media

import com.vedit.core.model.Formatting
import com.vedit.core.model.MediaItem

/**
 * Copying media into the project (MED-16), so the project keeps working after the picked files are moved or deleted.
 * The picked file is only read. Which items to copy, the copy's file name and the free-space rule are pure, here.
 */
object MediaCopies {
    /** Left free on the phone after copying, so copying never fills the storage. */
    const val RESERVE_BYTES = 256L * 1024 * 1024

    /**
     * Items still pointing at a picked file that can be read now (not in [missing]). Copies and recordings are already
     * project files (`file://…/projects/<id>/…`), so they are left out.
     */
    fun toCopy(media: List<MediaItem>, missing: Set<String>): List<MediaItem> =
        media.filter { it.id !in missing && !isProjectFile(it.uri) }

    /** True for a URI of a file in some project's own folder: a copy (MED-16) or a recording (AUD-07). */
    fun isProjectFile(uri: String): Boolean = uri.startsWith("file://") && "/projects/" in uri

    /** The copy's file name: the media id plus the picked file's extension, if it has a plain one. */
    fun fileName(item: MediaItem): String {
        val ext = item.displayName.substringAfterLast('.', "").lowercase().takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) }
        return if (ext == null) item.id else "${item.id}.$ext"
    }

    /** Bytes needed to copy [items]: their sizes plus [RESERVE_BYTES]. */
    fun requiredBytes(items: List<MediaItem>): Long = items.sumOf { it.fingerprint.sizeBytes } + RESERVE_BYTES

    /** Why [items] can't be copied with [freeBytes] free, or null when there is room. */
    fun storageProblem(items: List<MediaItem>, freeBytes: Long): String? {
        val need = requiredBytes(items)
        if (freeBytes >= need) return null
        return "Not enough free space to copy the media: it needs about ${Formatting.bytes(need)} free " +
            "(${Formatting.bytes(need - RESERVE_BYTES)} of media and ${Formatting.bytes(RESERVE_BYTES)} kept free), but only ${Formatting.bytes(freeBytes)} is free."
    }
}
