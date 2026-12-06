package com.vedit.engine.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContainerSnifferTest {
    private fun bytes(vararg parts: Any): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (p in parts) when (p) {
            is String -> out.write(p.toByteArray(Charsets.ISO_8859_1))
            is Int -> out.write(p)
            is ByteArray -> out.write(p)
        }
        return out.toByteArray()
    }

    private fun ftyp(brand: String) = bytes(0, 0, 0, 0x20, "ftyp", brand, 0, 0, 0, 0)

    @Test fun isoMediaBrands() {
        assertEquals(Container.MP4, ContainerSniffer.sniff(ftyp("isom")))
        assertEquals(Container.MP4, ContainerSniffer.sniff(ftyp("mp42")))
        assertEquals(Container.MOV, ContainerSniffer.sniff(ftyp("qt  ")))
        assertEquals(Container.M4A, ContainerSniffer.sniff(ftyp("M4A ")))
        assertEquals(Container.THREE_GP, ContainerSniffer.sniff(ftyp("3gp5")))
        assertEquals(Container.HEIF, ContainerSniffer.sniff(ftyp("heic")))
        assertEquals(Container.AVIF, ContainerSniffer.sniff(ftyp("avif")))
        assertEquals(Container.MOV, ContainerSniffer.sniff(bytes(0, 0, 0, 8, "wide")))
    }

    @Test fun riffFamily() {
        assertEquals(Container.WAV, ContainerSniffer.sniff(bytes("RIFF", 0, 0, 0, 0, "WAVEfmt ")))
        assertEquals(Container.WEBP, ContainerSniffer.sniff(bytes("RIFF", 0, 0, 0, 0, "WEBPVP8 ")))
        assertEquals(Container.AVI, ContainerSniffer.sniff(bytes("RIFF", 0, 0, 0, 0, "AVI LIST")))
    }

    @Test fun matroska() {
        val ebml = bytes(0x1A, 0x45, 0xDF, 0xA3, 0x9F, 0x42, 0x86, 0x81, 0x01, 0x42, 0x82, 0x84)
        assertEquals(Container.WEBM, ContainerSniffer.sniff(bytes(ebml, "webm")))
        assertEquals(Container.MKV, ContainerSniffer.sniff(bytes(ebml, "matroska")))
    }

    @Test fun imagesAndAudio() {
        assertEquals(Container.JPEG, ContainerSniffer.sniff(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals(Container.PNG, ContainerSniffer.sniff(bytes(0x89, "PNG", 0x0D, 0x0A)))
        assertEquals(Container.GIF, ContainerSniffer.sniff(bytes("GIF89a")))
        assertEquals(Container.FLAC, ContainerSniffer.sniff(bytes("fLaC")))
        assertEquals(Container.MP3, ContainerSniffer.sniff(bytes("ID3", 4, 0)))
        assertEquals(Container.MP3, ContainerSniffer.sniff(bytes(0xFF, 0xFB, 0x90, 0xC0)))
        assertEquals(Container.AAC, ContainerSniffer.sniff(bytes(0xFF, 0xF1, 0x50, 0x80)))
        assertEquals(Container.OGG, ContainerSniffer.sniff(bytes("OggS")))
    }

    @Test fun unknownAndShort() {
        assertNull(ContainerSniffer.sniff(bytes("hello world, plain text")))
        assertNull(ContainerSniffer.sniff(ByteArray(0)))
        assertNull(ContainerSniffer.sniff(bytes("G not a transport stream")))
    }

    @Test fun supportedListMatchesSpec() {
        // MED-02 formats plus MED-14 (MKV, WebM) are all importable.
        for (c in listOf(Container.MP4, Container.MOV, Container.JPEG, Container.PNG, Container.WEBP, Container.WAV,
            Container.MP3, Container.AAC, Container.FLAC, Container.MKV, Container.WEBM)) {
            assertEquals(c.label, true, c.supported)
        }
    }
}
