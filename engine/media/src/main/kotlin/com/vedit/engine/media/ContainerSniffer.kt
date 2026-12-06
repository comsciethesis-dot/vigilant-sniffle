package com.vedit.engine.media

import com.vedit.core.model.MediaType

/** File formats recognised from their first bytes. [supported] formats can be imported. */
enum class Container(val label: String, val kind: MediaType?, val supported: Boolean) {
    MP4("MP4", MediaType.VIDEO, true),
    MOV("MOV", MediaType.VIDEO, true),
    THREE_GP("3GP", MediaType.VIDEO, true),
    M4A("M4A", MediaType.AUDIO, true),
    MKV("MKV", MediaType.VIDEO, true),
    WEBM("WebM", MediaType.VIDEO, true),
    JPEG("JPEG", MediaType.IMAGE, true),
    PNG("PNG", MediaType.IMAGE, true),
    WEBP("WebP", MediaType.IMAGE, true),
    HEIF("HEIF", MediaType.IMAGE, true),
    AVIF("AVIF", MediaType.IMAGE, true),
    WAV("WAV", MediaType.AUDIO, true),
    MP3("MP3", MediaType.AUDIO, true),
    AAC("AAC", MediaType.AUDIO, true),
    FLAC("FLAC", MediaType.AUDIO, true),
    OGG("Ogg", MediaType.AUDIO, true),
    AVI("AVI", null, false),
    GIF("GIF", null, false),
    BMP("BMP", null, false),
    TIFF("TIFF", null, false),
    FLV("FLV", null, false),
    MPEG_TS("MPEG-TS", null, false),
    MPEG_PS("MPEG-PS", null, false),
    ASF("WMV/ASF", null, false),
    AMR("AMR", null, false),
    ;

    companion object {
        val SUPPORTED_LABELS: String = entries.filter { it.supported }.joinToString(", ") { it.label }
    }
}

/** Identifies a file's format from its leading bytes, independent of name or reported MIME type. */
object ContainerSniffer {
    /** Bytes callers should read from the start of the file. */
    const val HEADER_BYTES = 192

    fun sniff(header: ByteArray): Container? {
        val h = header
        fun at(offset: Int, ascii: String): Boolean =
            h.size >= offset + ascii.length && ascii.indices.all { h[offset + it] == ascii[it].code.toByte() }
        fun u(i: Int): Int = if (i < h.size) h[i].toInt() and 0xFF else -1

        if (at(4, "ftyp")) {
            val brand = if (h.size >= 12) String(h, 8, 4, Charsets.US_ASCII) else ""
            return when {
                brand == "qt  " -> Container.MOV
                brand.startsWith("M4A") || brand.startsWith("M4B") -> Container.M4A
                brand.startsWith("3g") -> Container.THREE_GP
                brand in setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1") -> Container.HEIF
                brand == "avif" || brand == "avis" -> Container.AVIF
                else -> Container.MP4
            }
        }
        if (at(4, "moov") || at(4, "mdat") || at(4, "wide") || at(4, "free") || at(4, "skip")) return Container.MOV
        if (u(0) == 0x1A && u(1) == 0x45 && u(2) == 0xDF && u(3) == 0xA3) {
            return if (String(h, Charsets.ISO_8859_1).contains("webm")) Container.WEBM else Container.MKV
        }
        if (at(0, "RIFF")) {
            return when {
                at(8, "WAVE") -> Container.WAV
                at(8, "WEBP") -> Container.WEBP
                at(8, "AVI ") -> Container.AVI
                else -> null
            }
        }
        if (u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF) return Container.JPEG
        if (u(0) == 0x89 && at(1, "PNG")) return Container.PNG
        if (at(0, "GIF8")) return Container.GIF
        if (at(0, "BM") && h.size >= 6) return Container.BMP
        if (at(0, "II*") || at(0, "MM")) return if (u(2) == 0x2A || u(3) == 0x2A) Container.TIFF else null
        if (at(0, "fLaC")) return Container.FLAC
        if (at(0, "OggS")) return Container.OGG
        if (at(0, "FLV")) return Container.FLV
        if (at(0, "#!AMR")) return Container.AMR
        if (u(0) == 0x30 && u(1) == 0x26 && u(2) == 0xB2 && u(3) == 0x75) return Container.ASF
        if (u(0) == 0x00 && u(1) == 0x00 && u(2) == 0x01 && u(3) == 0xBA) return Container.MPEG_PS
        if (u(0) == 0x47 && u(188) == 0x47) return Container.MPEG_TS
        if (at(0, "ID3")) return Container.MP3 // refined to AAC by the prober if the stream is AAC
        if (u(0) == 0xFF && (u(1) and 0xE0) == 0xE0) {
            val layer = (u(1) shr 1) and 0x3
            return if (layer == 0) Container.AAC else Container.MP3
        }
        return null
    }

    fun hex(header: ByteArray, count: Int = 8): String =
        header.take(count).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}
