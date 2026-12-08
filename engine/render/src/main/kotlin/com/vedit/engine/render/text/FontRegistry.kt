package com.vedit.engine.render.text

import android.content.res.AssetManager
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.ProjectFont
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** A font that can't be used, with the reason shown to the owner (never replaced by another silently). */
class FontUnavailable(message: String) : IOException(message)

/** A typeface ready for layout, and whether bold has to be drawn synthetically (no bold face). */
class FontChoice(val typeface: Typeface, val syntheticBold: Boolean)

/**
 * The fonts text can use (TXT-02): the bundled OFL fonts in the APK's assets, and fonts the owner
 * imported, which are copied into app storage ([dir]) as `<id>.ttf` or `<id>.otf` with their name in
 * `<id>.name`, so projects keep working after the original file is gone. Every typeface falls back to
 * the system fonts for characters it doesn't have, so emoji and other scripts render (Noto Color Emoji).
 * Thread-safe.
 */
class FontRegistry(private val assets: AssetManager, val dir: File) {
    private val cache = HashMap<Pair<String, Boolean>, FontChoice>()

    /** The typeface for [fontId] (bold face if [bold] and one exists); throws [FontUnavailable]. */
    @Synchronized
    fun choose(fontId: String, bold: Boolean): FontChoice = cache.getOrPut(fontId to bold) {
        val bundled = BundledFonts.byId(fontId)
        val font = when {
            bundled != null -> {
                val file = if (bold && bundled.bold != null) bundled.bold!! else bundled.regular
                try {
                    Font.Builder(assets, "$ASSET_DIR/$file").build()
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
        FontChoice(typeface, syntheticBold = bold && (bundled == null || bundled.bold == null))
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
    fun import(input: InputStream, displayName: String): ProjectFont {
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
            val target = File(dir, "$id.$ext")
            if (!target.exists() && !temp.renameTo(target)) throw FontUnavailable("\"$displayName\" could not be saved in the app's storage.")
            File(dir, "$id.name").writeText(name)
            synchronized(this) { cache.keys.removeAll { it.first == id } }
            return ProjectFont(id, name, sha, ext)
        } finally {
            temp.delete()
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
    }
}
