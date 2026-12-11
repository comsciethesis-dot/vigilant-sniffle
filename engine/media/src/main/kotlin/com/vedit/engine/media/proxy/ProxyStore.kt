package com.vedit.engine.media.proxy

import android.content.Context
import android.net.Uri
import com.vedit.core.model.MediaItem
import com.vedit.core.model.proxy.Proxies
import com.vedit.core.model.proxy.ProxyQuality
import com.vedit.core.model.proxy.ProxyRef
import java.io.File

/**
 * Where proxy files live (PRV-08): app storage that is never backed up (`no_backup/proxies`), one file per media
 * fingerprint and quality ([Proxies.fileName]), shared by every project. A proxy is written as `<name>.part` and
 * renamed when complete, so a file with the final name is always whole. Proxies are only copies for the preview:
 * deleting them never changes a project, and they are made again when needed.
 */
class ProxyStore(val dir: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, DIR))

    fun fileFor(item: MediaItem, quality: ProxyQuality): File = File(dir, Proxies.fileName(item.fingerprint, quality))

    /** The finished proxy of [item] at [quality], or null if there is none. */
    fun find(item: MediaItem, quality: ProxyQuality): ProxyRef? {
        val m = item.metadata
        val size = Proxies.size(m.width ?: 0, m.height ?: 0, quality) ?: return null
        val f = fileFor(item, quality)
        if (!f.isFile || f.length() == 0L) return null
        return ProxyRef(Uri.fromFile(f).toString(), size.width, size.height)
    }

    /** The finished proxies of [items] at [quality], by media id. */
    fun findAll(items: Collection<MediaItem>, quality: ProxyQuality): Map<String, ProxyRef> =
        items.mapNotNull { item -> find(item, quality)?.let { item.id to it } }.toMap()

    /** Bytes used by proxy files (finished and partial). */
    fun totalBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Number of finished proxy files. */
    fun count(): Int = dir.listFiles()?.count { it.name.endsWith(".mp4") } ?: 0

    /** Deletes every proxy file; returns the bytes freed. */
    fun clear(): Long {
        val bytes = totalBytes()
        dir.listFiles()?.forEach { it.delete() }
        return bytes
    }

    /** Removes partial files left by a job that was stopped (the app was killed while making one). */
    fun removePartials() {
        dir.listFiles()?.filter { it.name.endsWith(PART) }?.forEach { it.delete() }
    }

    /** Deletes the proxy at [uri] (it failed to decode), so it is made again. */
    fun discard(uri: String) {
        val path = Uri.parse(uri).path ?: return
        val f = File(path)
        if (f.parentFile?.canonicalPath == dir.canonicalPath) f.delete()
    }

    companion object {
        const val DIR = "proxies"
        const val PART = ".part"
    }
}
