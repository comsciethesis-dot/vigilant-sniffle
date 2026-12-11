package com.vedit.engine.render.codec

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import com.vedit.core.model.perf.CodecPreference

/**
 * Which video decoder opens a file. On a real phone this is the platform's own choice
 * ([MediaCodecList.findDecoderForFormat]), which puts hardware decoders first. On an emulator the
 * host-backed decoders (c2.goldfish.*) return no frames to a SurfaceTexture under swiftshader, so a
 * software decoder that supports the format (for example c2.android.avc.decoder) is preferred there.
 * That keeps the export and parity tests runnable in CI without changing what the phone uses.
 */
object DecoderChoice {
    /** True when running on the Android emulator (detected, not assumed: build properties). */
    val isEmulator: Boolean by lazy { EmulatorCheck.isEmulator(Build.HARDWARE, Build.PRODUCT, Build.FINGERPRINT) }

    /** The decoder name for [format], or null if the device has none. */
    fun videoDecoderFor(format: MediaFormat): String? {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        if (!CodecPreference.hardware) return softwareDecoderFor(list, format)
        if (isEmulator) softwareDecoderFor(list, format)?.let { return it }
        return list.findDecoderForFormat(format)
    }

    private fun softwareDecoderFor(list: MediaCodecList, format: MediaFormat): String? {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
        return list.codecInfos.firstOrNull { info ->
            !info.isEncoder && info.isSoftwareOnly && mime in info.supportedTypes && supports(info, mime, format)
        }?.name
    }

    private fun supports(info: MediaCodecInfo, mime: String, format: MediaFormat): Boolean = try {
        info.getCapabilitiesForType(mime).isFormatSupported(format)
    } catch (e: IllegalArgumentException) {
        false
    }
}

/** Pure check of the build properties that mark an emulator image; unit-tested. */
object EmulatorCheck {
    fun isEmulator(hardware: String?, product: String?, fingerprint: String?): Boolean {
        val hw = hardware.orEmpty().lowercase()
        val prod = product.orEmpty().lowercase()
        val fp = fingerprint.orEmpty().lowercase()
        return hw == "ranchu" || hw == "goldfish" || hw.startsWith("vbox") ||
            prod.startsWith("sdk_") || prod.contains("_sdk_") || prod.startsWith("sdk") && prod.contains("x86") ||
            fp.startsWith("generic") || fp.contains("/sdk_gphone") || fp.contains("emulator")
    }
}
