package com.vedit.engine.media.device

import com.vedit.core.model.Formatting
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Plain-text capabilities report (DEV-02) for the owner to bring to a later development session. */
object DeviceReport {
    fun format(c: DeviceCapabilities, appVersion: String): String = buildString {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date(c.capturedAtMs))
        appendLine("VEDIT Studio device capabilities report")
        appendLine("App version: $appVersion")
        appendLine("Captured: $time")
        appendLine("All values below were read from Android APIs on this device.")
        appendLine()
        section("Device")
        kv("Manufacturer / model", "${c.manufacturer} ${c.model} (${c.device})")
        kv("SoC (Build.SOC_*)", "${c.socManufacturer} ${c.socModel}")
        kv("Hardware", c.hardware)
        kv("Android", "${c.androidRelease} (API ${c.sdkInt}), security patch ${c.securityPatch}")
        kv("ABIs", c.abis.joinToString(", "))
        kv("CPU cores", c.cpuCores.toString())
        section("Memory")
        kv("Physical RAM (totalMem)", Formatting.bytes(c.memory.totalBytes))
        kv("Advertised RAM", Formatting.bytes(c.memory.advertisedBytes))
        kv("Available now", Formatting.bytes(c.memory.availableBytes))
        kv("Low-memory threshold", Formatting.bytes(c.memory.lowMemoryThresholdBytes))
        kv("Low memory now", c.memory.lowMemory.toString())
        kv("App heap class", "${c.memory.memoryClassMb} MB (large: ${c.memory.largeMemoryClassMb} MB)")
        section("GPU (offscreen OpenGL ES context)")
        if (c.gl.error != null) kv("Error", c.gl.error)
        kv("Renderer", c.gl.renderer ?: "not available")
        kv("Vendor", c.gl.vendor ?: "not available")
        kv("Version", c.gl.version ?: "not available")
        kv("GLSL", c.gl.shadingLanguageVersion ?: "not available")
        kv("Max texture size", c.gl.maxTextureSize?.toString() ?: "not available")
        section("Display")
        c.display?.let {
            kv("Physical mode", "${it.widthPx}×${it.heightPx} @ ${"%.1f".format(Locale.US, it.refreshRateHz)} Hz")
            kv("HDR types", it.hdrTypes.ifEmpty { listOf("none") }.joinToString(", "))
        } ?: kv("Display", "not available")
        section("Thermal")
        kv("Status", c.thermal.statusName)
        kv("Headroom (10 s forecast)", c.thermal.headroom10s?.let { "%.2f".format(Locale.US, it) } ?: "not reported")
        section("Storage (app data partition)")
        kv("Free", Formatting.bytes(c.storage.appDataFreeBytes))
        kv("Total", Formatting.bytes(c.storage.appDataTotalBytes))
        section("Video codecs (H.264, HEVC, VP9, AV1)")
        if (c.videoCodecs.isEmpty()) appendLine("  none reported")
        c.videoCodecs.forEach { codec(it) }
        section("Audio codecs")
        c.audioCodecs.forEach {
            appendLine("  ${it.codecLabel} ${if (it.isEncoder) "encoder" else "decoder"}: ${it.name} [${flags(it)}]")
        }
    }

    private fun StringBuilder.codec(c: CodecCapability) {
        appendLine("  ${c.codecLabel} ${if (c.isEncoder) "ENCODER" else "decoder"}: ${c.name}")
        appendLine("    flags: ${flags(c)}; max instances: ${c.maxInstances}")
        if (c.maxWidth != null) appendLine("    max size: ${c.maxWidth}×${c.maxHeight}, max fps: ${c.maxFrameRate}, max bitrate: ${c.maxBitrate?.let { "${it / 1000} kbps" } ?: "?"}")
        appendLine("    1080p60: ${yn(c.supports1080p60)}, 2160p30: ${yn(c.supports2160p30)}, 2160p60: ${yn(c.supports2160p60)}")
        if (c.profiles.isNotEmpty()) appendLine("    profiles: ${c.profiles.joinToString(", ")}")
        if (c.performancePoints.isNotEmpty()) appendLine("    performance points: ${c.performancePoints.joinToString("; ")}")
    }

    private fun flags(c: CodecCapability) = listOfNotNull(
        if (c.hardwareAccelerated) "hardware" else "software",
        "software-only".takeIf { c.softwareOnly },
        "vendor".takeIf { c.vendor },
        "alias".takeIf { c.alias },
    ).joinToString(", ")

    private fun yn(b: Boolean?) = when (b) { true -> "yes"; false -> "no"; null -> "?" }

    private fun StringBuilder.section(title: String) {
        appendLine()
        appendLine("== $title ==")
    }

    private fun StringBuilder.kv(k: String, v: String) {
        appendLine("  $k: $v")
    }
}
