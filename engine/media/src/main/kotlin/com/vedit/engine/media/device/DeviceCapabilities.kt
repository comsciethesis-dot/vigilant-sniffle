package com.vedit.engine.media.device

/** Snapshot of what this device reports about itself (DEV-01). Every value comes from a platform API. */
data class DeviceCapabilities(
    val capturedAtMs: Long,
    val manufacturer: String,
    val model: String,
    val device: String,
    val socManufacturer: String,
    val socModel: String,
    val hardware: String,
    val androidRelease: String,
    val sdkInt: Int,
    val securityPatch: String,
    val abis: List<String>,
    val cpuCores: Int,
    val memory: MemoryCapabilities,
    val gl: GlInfo,
    val display: DisplayInfo?,
    val thermal: ThermalInfo,
    val storage: StorageInfo,
    val videoCodecs: List<CodecCapability>,
    val audioCodecs: List<CodecCapability>,
)

data class MemoryCapabilities(
    /** Physical RAM visible to the OS (ActivityManager.MemoryInfo.totalMem). Excludes extended/virtual RAM. */
    val totalBytes: Long,
    /** RAM the manufacturer advertises (MemoryInfo.advertisedMem), for comparison only. */
    val advertisedBytes: Long,
    val availableBytes: Long,
    val lowMemoryThresholdBytes: Long,
    val lowMemory: Boolean,
    val memoryClassMb: Int,
    val largeMemoryClassMb: Int,
)

data class GlInfo(
    val renderer: String?,
    val vendor: String?,
    val version: String?,
    val shadingLanguageVersion: String?,
    val maxTextureSize: Int?,
    val error: String?,
)

data class DisplayInfo(val widthPx: Int, val heightPx: Int, val refreshRateHz: Float, val hdrTypes: List<String>)

data class ThermalInfo(val status: Int, val statusName: String, val headroom10s: Float?)

data class StorageInfo(val appDataTotalBytes: Long, val appDataFreeBytes: Long)

data class CodecCapability(
    val name: String,
    val mime: String,
    val codecLabel: String,
    val isEncoder: Boolean,
    val hardwareAccelerated: Boolean,
    val softwareOnly: Boolean,
    val vendor: Boolean,
    val alias: Boolean,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val maxFrameRate: Int?,
    val maxBitrate: Int?,
    val maxInstances: Int,
    val supports1080p60: Boolean?,
    val supports2160p30: Boolean?,
    val supports2160p60: Boolean?,
    val profiles: List<String>,
    val performancePoints: List<String>,
)
