package com.vedit.core.project.ai

import com.vedit.core.model.Formatting
import com.vedit.core.model.ai.AiModelFile
import com.vedit.core.model.ai.AiModelManifest
import com.vedit.core.model.ai.Detection
import com.vedit.core.model.ai.ImportedFile
import com.vedit.core.model.ai.ModelChecks
import com.vedit.core.model.ai.ModelDetector
import com.vedit.core.model.ai.VisionModels
import com.vedit.core.model.ai.ModelPrecision
import com.vedit.core.project.AtomicFileWriter
import com.vedit.core.project.ai.ModelStore.Companion.toHex
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/** An import failed for a reason the owner can act on; [message] is that reason. */
class ModelImportException(message: String) : Exception(message)

/**
 * Imports a model from what the owner picked (AI-01): loose files, or a `.tar.bz2`, `.tar.gz`, `.tar` or `.zip`
 * archive (sherpa-onnx's own release format), read as streams and never changed. Files are unpacked into a staging
 * folder with their SHA-256 computed on the way, [ModelDetector] decides what the model is and which files it needs,
 * only those are kept, and the model's folder appears in one rename with its manifest inside. A failure or Cancel
 * removes everything it wrote. Nothing is downloaded.
 */
class ModelImport(
    private val store: ModelStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val freeBytes: (File) -> Long = { it.usableSpace },
) {
    /** One picked file: its display [name], its size if known (0 if not) and a way to read it. */
    class Source(val name: String, val bytes: Long, val open: () -> InputStream)

    /** The imported model and what was left out of the import. */
    data class Result(val manifest: AiModelManifest, val leftOut: Int)

    private class Staged(val path: String, val bytes: Long, val sha256: String)

    fun run(
        sources: List<Source>,
        precision: ModelPrecision,
        cancelled: () -> Boolean = { false },
        progress: (fraction: Float, text: String) -> Unit = { _, _ -> },
    ): Result {
        require(sources.isNotEmpty()) { "Nothing to import" }
        store.root.mkdirs()
        val total = sources.sumOf { it.bytes.coerceAtLeast(0) }
        val free = freeBytes(store.root)
        val need = total + total / 2 + MARGIN
        if (total > 0 && free < need) {
            throw ModelImportException("Not enough free space to import: about ${Formatting.bytes(need)} is needed and ${Formatting.bytes(free)} is free.")
        }
        val id = UUID.randomUUID().toString()
        val staging = store.newWorkDir(ModelStore.STAGING, id)
        val incoming = File(store.root, "${ModelStore.INCOMING}$id")
        var committed = false
        try {
            val staged = LinkedHashMap<String, Staged>()
            var skipped = 0
            var doneBefore = 0L
            for (s in sources) {
                val counted = Counting(s.open())
                BufferedInputStream(counted, 1 shl 16).use { input ->
                    val report = { name: String ->
                        val f = if (total > 0) ((doneBefore + counted.count).toDouble() / total).toFloat().coerceIn(0f, 1f) * UNPACK_SHARE else -1f
                        progress(f, "Unpacking $name")
                    }
                    skipped += unpack(s.name, input, staging, staged, cancelled, report)
                }
                doneBefore += s.bytes.coerceAtLeast(counted.count)
            }
            if (cancelled()) throw ModelJobCancelled()
            progress(UNPACK_SHARE, "Recognising the model")
            val sourceName = sources.joinToString("\n") { it.name }
            // A picture model (.tflite) says what it is in its own metadata; read it from the staged copy.
            val detection = ModelDetector.detect(staged.values.map { st ->
                val lower = st.path.lowercase()
                val kind = when {
                    lower.endsWith(".tflite") -> File(staging, st.path).inputStream().buffered().use { VisionModels.sniff(it) }
                    // FX-16: a MediaPipe .task bundle is a zip that MediaPipe reads whole; only its entry names are looked at.
                    lower.endsWith(".task") -> VisionModels.sniffTask(VisionModels.zipEntryNames(tailOf(File(staging, st.path))))
                    else -> null
                }
                ImportedFile(st.path, st.bytes, kind)
            }, sourceName, precision)
            val found = when (detection) {
                is Detection.NotRecognised -> throw ModelImportException(detection.reason)
                is Detection.Found -> detection
            }
            val top = commonTop(found.roles.map { it.second })
            val files = found.roles.map { (role, path) ->
                val st = staged.getValue(path)
                AiModelFile(role, path.removePrefix(top), st.bytes, st.sha256)
            }
            val checksum = ModelChecks.combinedChecksum(files)
            store.list().firstOrNull { it.checksum == checksum }?.let { throw ModelImportException("This model is already imported as \"${it.name}\".") }
            incoming.deleteRecursively()
            incoming.mkdirs()
            for ((_, path) in found.roles) {
                val target = File(incoming, path.removePrefix(top))
                target.parentFile?.mkdirs()
                Files.move(File(staging, path).toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            val manifest = AiModelManifest(
                id = id,
                name = ModelDetector.displayName(sources.first().name),
                task = found.task,
                architecture = found.architecture,
                files = files,
                sizeBytes = files.sumOf { it.bytes },
                checksum = checksum,
                ramEstimateBytes = ModelChecks.ramEstimate(files),
                importedAtMs = clock(),
                source = sources.joinToString(", ") { it.name },
            )
            AtomicFileWriter().write(File(incoming, ModelStore.MANIFEST), ModelStore.json.encodeToString(AiModelManifest.serializer(), manifest).toByteArray(Charsets.UTF_8))
            if (cancelled()) throw ModelJobCancelled()
            store.commit(incoming, id)
            committed = true
            return Result(manifest, skipped + found.dropped.size)
        } finally {
            staging.deleteRecursively()
            if (!committed) incoming.deleteRecursively()
        }
    }

    /** Unpacks one picked file into [staging]; returns how many entries were skipped as not needed. */

    /** The last bytes of [file] (up to 1 MB): enough for a `.task` bundle's zip directory (FX-16). */
    private fun tailOf(file: File): ByteArray = java.io.RandomAccessFile(file, "r").use { f ->
        val n = minOf(f.length(), TAIL_BYTES.toLong()).toInt()
        ByteArray(n).also { f.seek(f.length() - n); f.readFully(it) }
    }
    private fun unpack(name: String, input: BufferedInputStream, staging: File, staged: MutableMap<String, Staged>, cancelled: () -> Boolean, report: (String) -> Unit): Int {
        input.mark(HEAD)
        val head = ByteArray(HEAD)
        val n = input.readNBytes(head, 0, HEAD)
        input.reset()
        // FX-16: a MediaPipe .task bundle is a zip, but MediaPipe needs it whole: keep it as one file.
        val kind = if (name.lowercase().endsWith(".task")) Kind.FILE else kindOf(head, n)
        return when (kind) {
            Kind.BZIP2 -> tar(BufferedInputStream(BZip2CompressorInputStream(input, true), 1 shl 16), staging, staged, cancelled, report)
            Kind.GZIP -> tar(BufferedInputStream(GzipCompressorInputStream(input, true), 1 shl 16), staging, staged, cancelled, report)
            Kind.TAR -> tar(input, staging, staged, cancelled, report)
            Kind.ZIP -> zip(input, staging, staged, cancelled, report)
            Kind.XZ -> throw ModelImportException("\"$name\" is an .xz archive, which this app can't unpack. Use the .tar.bz2 archive of the model, or unpack it and pick its files.")
            Kind.FILE -> {
                val path = safePath(name.substringAfterLast('/')) ?: throw ModelImportException("\"$name\" has a name that can't be used.")
                if (ModelDetector.isJunk(path)) 1 else { write(path, input, -1, staging, staged, cancelled); report(path); 0 }
            }
        }
    }

    private fun tar(input: InputStream, staging: File, staged: MutableMap<String, Staged>, cancelled: () -> Boolean, report: (String) -> Unit): Int {
        var skipped = 0
        val tar = TarArchiveInputStream(input)
        while (true) {
            if (cancelled()) throw ModelJobCancelled()
            val e = tar.nextEntry ?: break
            if (e.isDirectory) continue
            val path = safePath(e.name)
            if (path == null || !e.isFile || ModelDetector.isJunk(path)) { skipped++; continue }
            write(path, tar, e.size, staging, staged, cancelled)
            report(path.substringAfterLast('/'))
        }
        return skipped
    }

    private fun zip(input: InputStream, staging: File, staged: MutableMap<String, Staged>, cancelled: () -> Boolean, report: (String) -> Unit): Int {
        var skipped = 0
        val zip = ZipInputStream(input)
        while (true) {
            if (cancelled()) throw ModelJobCancelled()
            val e = zip.nextEntry ?: break
            if (e.isDirectory) continue
            val path = safePath(e.name)
            if (path == null || ModelDetector.isJunk(path)) { skipped++; continue }
            write(path, zip, e.size, staging, staged, cancelled)
            report(path.substringAfterLast('/'))
        }
        return skipped
    }

    /** Copies one entry into [staging] (never outside it), hashing it on the way. */
    private fun write(path: String, input: InputStream, size: Long, staging: File, staged: MutableMap<String, Staged>, cancelled: () -> Boolean) {
        val free = freeBytes(store.root)
        if (size > 0 && free < size + MARGIN) {
            throw ModelImportException("Not enough free space: $path needs ${Formatting.bytes(size)} and ${Formatting.bytes(free)} is free.")
        }
        val target = File(staging, path)
        if (!target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) throw ModelImportException("The archive has a file outside its folder ($path); it was not imported.")
        target.parentFile?.mkdirs()
        val md = MessageDigest.getInstance("SHA-256")
        var written = 0L
        FileOutputStream(target).use { out ->
            val buf = ByteArray(ModelStore.BLOCK)
            while (true) {
                if (cancelled()) throw ModelJobCancelled()
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                md.update(buf, 0, n)
                written += n
                if (written % (64L shl 20) < n && freeBytes(store.root) < MARGIN) {
                    throw ModelImportException("The phone ran out of free space while unpacking $path.")
                }
            }
            out.flush()
            out.fd.sync()
        }
        staged[path] = Staged(path, written, md.digest().toHex())
    }

    private enum class Kind { BZIP2, GZIP, XZ, ZIP, TAR, FILE }

    private fun kindOf(h: ByteArray, n: Int): Kind = when {
        n >= 3 && h[0] == 'B'.code.toByte() && h[1] == 'Z'.code.toByte() && h[2] == 'h'.code.toByte() -> Kind.BZIP2
        n >= 2 && h[0] == 0x1f.toByte() && h[1] == 0x8b.toByte() -> Kind.GZIP
        n >= 6 && h[0] == 0xfd.toByte() && h[1] == '7'.code.toByte() && h[2] == 'z'.code.toByte() && h[3] == 'X'.code.toByte() && h[4] == 'Z'.code.toByte() -> Kind.XZ
        n >= 4 && h[0] == 'P'.code.toByte() && h[1] == 'K'.code.toByte() && h[2] == 3.toByte() && h[3] == 4.toByte() -> Kind.ZIP
        n >= 262 && String(h, 257, 5, Charsets.US_ASCII) == "ustar" -> Kind.TAR
        else -> Kind.FILE
    }

    private class Counting(input: InputStream) : FilterInputStream(input) {
        @Volatile var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
        override fun skip(n: Long): Long = super.skip(n).also { count += it }
    }

    companion object {
        private const val HEAD = 512
        private const val TAIL_BYTES = 1 shl 20
        /** Free space kept beyond what an import writes. */
        const val MARGIN = 64L * 1024 * 1024
        /** Share of the progress bar for unpacking; the rest is recognising and moving files into place. */
        private const val UNPACK_SHARE = 0.95f

        /** [raw] as a safe relative path ("a/b.onnx"), or null if it would leave the folder or is empty. */
        fun safePath(raw: String): String? {
            val parts = raw.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            if (parts.isEmpty() || parts.any { it == ".." }) return null
            return parts.joinToString("/")
        }

        /** The folder all [paths] share at the top ("sherpa-onnx-whisper-tiny.en/"), or "" if they don't share one. */
        fun commonTop(paths: List<String>): String {
            val firsts = paths.map { if ('/' in it) it.substringBefore('/') + "/" else "" }.toSet()
            return if (firsts.size == 1) firsts.first() else ""
        }
    }
}
