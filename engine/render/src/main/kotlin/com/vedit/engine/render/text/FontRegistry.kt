package com.vedit.engine.render.text

import android.content.res.AssetManager
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.util.LruCache
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.FontFace
import com.vedit.core.model.text.ProjectFont
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** A font that can't be used, with the reason shown to the owner (never replaced by another silently). */
class FontUnavailable(message: String) : IOException(message)

/** A typeface ready for layout, and whether bold has to be drawn synthetically (no bold face or weight). */
class FontChoice(val typeface: Typeface, val syntheticBold: Boolean)

/** An import's result: the font, and whether the same file was already imported (nothing was copied). */
class FontImport(val font: ProjectFont, val duplicate: Boolean)

/**
 * The fonts text can use (TXT-02, TXT-15): the 150 bundled fonts in the APK's assets ([BundledFonts]), and fonts the
 * owner imported, which are copied into app storage ([dir]) as `<id>.ttf` or `<id>.otf` with their shown name in
 * `<id>.name`, so projects keep working after the original file is gone. Every typeface falls back to the system fonts
 * for characters it doesn't have, so emoji and other scripts render (Noto Color Emoji).
 *
 * Memory: nothing is loaded until a font is used. Font files are read once into direct buffers kept in a small LRU
 * ([MAX_BUFFER_BYTES]); each weight of a variable font is a [Font] over the same buffer; typefaces are kept in an LRU
 * of [MAX_TYPEFACES]. A font that drops out is freed by the garbage collector once no layout uses it. Thread-safe.
 */
class FontRegistry(private val assets: AssetManager, val dir: File) {
    private data class Key(val fontId: String, val face: FontFace)

    private val cache = object : LruCache<Key, FontChoice>(MAX_TYPEFACES) {}
    private val buffers = object : LruCache<String, ByteBuffer>(MAX_BUFFER_BYTES) {
        override fun sizeOf(key: String, value: ByteBuffer): Int = value.capacity()
    }

    /** The typeface for [fontId] at [weight] (100..1000), with Bold on top if [bold]; throws [FontUnavailable]. */
    @Synchronized
    fun choose(fontId: String, bold: Boolean, weight: Int = 400): FontChoice {
        val bundled = BundledFonts.byId(fontId)
        val face = when {
            bundled != null -> FontFace.of(bundled, weight, bold)
            else -> FontFace.imported(weight, bold)
        }
        val key = Key(fontId, face)
        cache.get(key)?.let { return it }
        val font = when {
            bundled != null -> {
                val file = if (face.useBoldFile) bundled.bold!! else bundled.regular
                try {
                    val b = Font.Builder(assetBuffer(file))
                    face.axisWeight?.let { b.setFontVariationSettings("'wght' $it").setWeight(it.coerceIn(1, 1000)) }
                    if (face.useBoldFile) b.setWeight(700)
                    b.build()
                } catch (e: Exception) {
                    throw FontUnavailable("The built-in font ${bundled.name} could not be loaded: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            BundledFonts.isImported(fontId) -> {
                val file = fileOf(fontId) ?: throw FontUnavailable("The imported font \"${nameOf(fontId) ?: fontId}\" is no longer in the app's storage. Import the font file again.")
                try {
                    Font.Builder(file).build()
                } catch (e: Exception) {
                    throw FontUnavailable("The imported font \"${nameOf(fontId) ?: fontId}\" can't be read: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            else -> throw FontUnavailable("The font \"$fontId\" is not known to this version of the app.")
        }
        val typeface = Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build()).setSystemFallback("sans-serif").build()
        return FontChoice(typeface, face.syntheticBold).also { cache.put(key, it) }
    }

    /** The asset [file] as a direct buffer, read once and shared by every weight drawn from it. */
    private fun assetBuffer(file: String): ByteBuffer {
        buffers.get(file)?.let { return it.duplicate() }
        val bytes = assets.open("$ASSET_DIR/$file").use { it.readBytes() }
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buf.put(bytes).flip()
        buffers.put(file, buf)
        return buf.duplicate()
    }

    /** Forgets every loaded font (memory pressure); fonts load again when next used. */
    @Synchronized
    fun trim() {
        cache.evictAll()
        buffers.evictAll()
    }

    /** Fonts imported on this phone (any project), by name. */
    fun imported(): List<ProjectFont> = dir.listFiles().orEmpty()
        .filter { it.extension == "ttf" || it.extension == "otf" }
        .map { f -> ProjectFont(f.nameWithoutExtension, nameOf(f.nameWithoutExtension) ?: f.nameWithoutExtension, "", f.extension) }
        .sortedBy { it.name.lowercase() }

    fun fileOf(id: String): File? = listOf("ttf", "otf").map { File(dir, "$id.$it") }.firstOrNull { it.isFile }

    fun nameOf(id: String): String? = File(dir, "$id.name").takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null }

    /**
     * Copies a TTF or OTF from [input] into app storage (atomically: temp file, sync, rename) and checks
     * that Android can use it. [displayName] is the picked file's name. The same file imported twice
     * gives the same id. Throws [FontUnavailable] with the reason for files that are not usable fonts.
     */
    fun import(input: InputStream, displayName: String): FontImport {
        dir.mkdirs()
        val temp = File.createTempFile("import", ".tmp", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            temp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    size += n
                    if (size > MAX_BYTES) throw FontUnavailable("\"$displayName\" is larger than ${MAX_BYTES / 1024 / 1024} MB, which is too large for a font.")
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
                out.fd.sync()
            }
            val ext = sniff(temp) ?: throw FontUnavailable("\"$displayName\" is not a TrueType (.ttf) or OpenType (.otf) font.")
            try {
                Font.Builder(temp).build()
            } catch (e: Exception) {
                throw FontUnavailable("\"$displayName\" can't be used as a font: ${e.message ?: e.javaClass.simpleName}")
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            val id = BundledFonts.IMPORTED_PREFIX + sha.take(16)
            val name = displayName.substringBeforeLast('.').ifBlank { "Imported font" }
            fileOf(id)?.let { return FontImport(ProjectFont(id, nameOf(id) ?: name, sha, it.extension), duplicate = true) }
            val target = File(dir, "$id.$ext")
            if (!temp.renameTo(target)) throw FontUnavailable("\"$displayName\" could not be saved in the app's storage.")
            writeName(id, name)
            forget(id)
            return FontImport(ProjectFont(id, name, sha, ext), duplicate = false)
        } finally {
            temp.delete()
        }
    }

    /**
     * Changes the name an imported font is shown with (TXT-15). Only the label file changes; the font file is untouched.
     * Returns false if the font isn't there or the name is blank.
     */
    fun rename(id: String, name: String): Boolean {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty() || fileOf(id) == null) return false
        writeName(id, clean)
        return true
    }

    /**
     * Removes an imported font from the app's storage (TXT-15). Projects that use it then report it missing until it is
     * imported again; the original file the owner picked was never touched. Returns false if nothing was removed.
     */
    fun delete(id: String): Boolean {
        if (!BundledFonts.isImported(id)) return false
        val file = fileOf(id) ?: return false
        forget(id)
        val ok = file.delete()
        File(dir, "$id.name").delete()
        return ok
    }

    @Synchronized
    private fun forget(id: String) {
        cache.snapshot().keys.filter { it.fontId == id }.forEach { cache.remove(it) }
    }

    /** Writes the shown name atomically (temp file, sync, rename). */
    private fun writeName(id: String, name: String) {
        val tmp = File(dir, "$id.name.tmp")
        tmp.outputStream().use { it.write(name.toByteArray()); it.fd.sync() }
        if (!tmp.renameTo(File(dir, "$id.name"))) {
            tmp.delete()
            throw FontUnavailable("The font's name could not be saved in the app's storage.")
        }
    }

    /** "ttf" or "otf" from the file's first bytes, or null. */
    private fun sniff(f: File): String? {
        val head = ByteArray(4)
        f.inputStream().use { if (it.read(head) < 4) return null }
        val tag = String(head, Charsets.ISO_8859_1)
        return when {
            head[0] == 0.toByte() && head[1] == 1.toByte() && head[2] == 0.toByte() && head[3] == 0.toByte() -> "ttf"
            tag == "true" -> "ttf"
            tag == "OTTO" -> "otf"
            else -> null
        }
    }

    companion object {
        const val ASSET_DIR = "fonts"
        const val MAX_BYTES = 30L * 1024 * 1024
        /** Typefaces kept ready (a typeface per font and weight). */
        const val MAX_TYPEFACES = 48
        /** Bundled font files kept in memory at once. */
        const val MAX_BUFFER_BYTES = 24 * 1024 * 1024
        const val MAX_NAME = 60
    }
}
