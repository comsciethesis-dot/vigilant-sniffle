package com.vedit.core.project

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * Crash-safe file replacement (PRJ-03): write a temp file in the same directory, flush and fsync it,
 * then atomically rename it over the target. A reader sees either the old file or the new file,
 * never a partial one.
 *
 * [streamWrapper] and [beforeRename] exist so tests can inject failures mid-write.
 */
class AtomicFileWriter(
    private val streamWrapper: (OutputStream) -> OutputStream = { it },
    private val beforeRename: (temp: File) -> Unit = {},
) {
    fun write(target: File, bytes: ByteArray) {
        val dir = target.absoluteFile.parentFile ?: throw IOException("No parent directory for $target")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create directory $dir")
        val temp = File(dir, "${target.name}$TEMP_MARKER${UUID.randomUUID()}")
        var renamed = false
        try {
            FileOutputStream(temp).use { fos ->
                val out = streamWrapper(fos)
                out.write(bytes)
                out.flush()
                fos.fd.sync()
            }
            beforeRename(temp)
            Files.move(
                temp.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
            renamed = true
            syncDirectory(dir)
        } finally {
            if (!renamed) temp.delete()
        }
    }

    companion object {
        const val TEMP_MARKER = ".tmp-"

        /** True for temp files left behind by a write that was interrupted (for example by a crash). */
        fun isTempFile(file: File): Boolean = file.name.contains(TEMP_MARKER)

        /** Removes leftover temp files in [dir]. Safe to call while no write is in progress. */
        fun cleanTempFiles(dir: File) {
            dir.listFiles()?.filter { it.isFile && isTempFile(it) }?.forEach { it.delete() }
        }

        /** Makes the rename itself durable. Not every filesystem allows opening a directory; then the rename is still atomic. */
        fun syncDirectory(dir: File) {
            try {
                FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
            } catch (_: IOException) {
            } catch (_: UnsupportedOperationException) {
            }
        }
    }
}
