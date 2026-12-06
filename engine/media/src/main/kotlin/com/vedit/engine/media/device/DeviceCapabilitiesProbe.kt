package com.vedit.engine.media.device

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES30
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.view.Display
import com.vedit.engine.media.CodecNames

/**
 * Collects [DeviceCapabilities] from real platform APIs (DEV-01). Must be called off the main thread:
 * it creates a temporary offscreen EGL context to read the GPU renderer string.
 */
class DeviceCapabilitiesProbe(private val context: Context) {

    fun probe(): DeviceCapabilities {
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val pm = context.getSystemService(PowerManager::class.java)
        val stat = StatFs(context.filesDir.absolutePath)
        val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        return DeviceCapabilities(
            capturedAtMs = System.currentTimeMillis(),
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            device = Build.DEVICE,
            socManufacturer = Build.SOC_MANUFACTURER,
            socModel = Build.SOC_MODEL,
            hardware = Build.HARDWARE,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            abis = Build.SUPPORTED_ABIS.toList(),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            memory = MemoryCapabilities(
                totalBytes = mi.totalMem,
                advertisedBytes = mi.advertisedMem,
                availableBytes = mi.availMem,
                lowMemoryThresholdBytes = mi.threshold,
                lowMemory = mi.lowMemory,
                memoryClassMb = am.memoryClass,
                largeMemoryClassMb = am.largeMemoryClass,
            ),
            gl = readGl(),
            display = readDisplay(),
            thermal = ThermalInfo(
                status = pm.currentThermalStatus,
                statusName = thermalName(pm.currentThermalStatus),
                headroom10s = pm.getThermalHeadroom(10).takeUnless { it.isNaN() },
            ),
            storage = StorageInfo(stat.totalBytes, stat.availableBytes),
            videoCodecs = codecs.flatMap { info -> VIDEO_TYPES.mapNotNull { type -> describe(info, type) } }
                .sortedWith(compareBy({ it.mime }, { it.isEncoder }, { !it.hardwareAccelerated }, { it.name })),
            audioCodecs = codecs.flatMap { info -> AUDIO_TYPES.mapNotNull { type -> describe(info, type) } }
                .sortedWith(compareBy({ it.mime }, { it.isEncoder }, { it.name })),
        )
    }

    private fun describe(info: MediaCodecInfo, type: String): CodecCapability? {
        if (info.supportedTypes.none { it.equals(type, ignoreCase = true) }) return null
        val caps = try { info.getCapabilitiesForType(type) } catch (_: Exception) { return null }
        val video = caps.videoCapabilities
        fun supports(w: Int, h: Int, fps: Double): Boolean? = video?.let {
            try { it.areSizeAndRateSupported(w, h, fps) } catch (_: Exception) { null }
        }
        return CodecCapability(
            name = info.name,
            mime = type,
            codecLabel = CodecNames.of(type),
            isEncoder = info.isEncoder,
            hardwareAccelerated = info.isHardwareAccelerated,
            softwareOnly = info.isSoftwareOnly,
            vendor = info.isVendor,
            alias = info.isAlias,
            maxWidth = video?.supportedWidths?.upper,
            maxHeight = video?.supportedHeights?.upper,
            maxFrameRate = video?.supportedFrameRates?.upper,
            maxBitrate = video?.bitrateRange?.upper ?: caps.audioCapabilities?.bitrateRange?.upper,
            maxInstances = caps.maxSupportedInstances,
            supports1080p60 = supports(1920, 1080, 60.0),
            supports2160p30 = supports(3840, 2160, 30.0),
            supports2160p60 = supports(3840, 2160, 60.0),
            profiles = caps.profileLevels.mapNotNull { CodecNames.profile(type, it.profile) }.distinct(),
            performancePoints = video?.supportedPerformancePoints?.map { it.toString() }.orEmpty(),
        )
    }

    private fun readDisplay(): DisplayInfo? = try {
        val d = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val mode = d.mode
        DisplayInfo(
            widthPx = mode.physicalWidth,
            heightPx = mode.physicalHeight,
            refreshRateHz = mode.refreshRate,
            hdrTypes = d.hdrCapabilities?.supportedHdrTypes?.map { hdrName(it) }.orEmpty(),
        )
    } catch (_: Exception) {
        null
    }

    /** Reads GL strings from a throwaway 1×1 pbuffer ES 3 context. */
    private fun readGl(): GlInfo {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return glError("eglGetDisplay failed")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return glError("eglInitialize failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
        var ctx = EGL14.EGL_NO_CONTEXT
        var surface = EGL14.EGL_NO_SURFACE
        try {
            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                return glError("No EGL config supports OpenGL ES 3 pbuffers")
            }
            ctx = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            if (ctx == EGL14.EGL_NO_CONTEXT) return glError("eglCreateContext (ES 3) failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, surface, surface, ctx)) return glError("eglMakeCurrent failed")
            val maxTex = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
            return GlInfo(
                renderer = GLES30.glGetString(GLES30.GL_RENDERER),
                vendor = GLES30.glGetString(GLES30.GL_VENDOR),
                version = GLES30.glGetString(GLES30.GL_VERSION),
                shadingLanguageVersion = GLES30.glGetString(GLES30.GL_SHADING_LANGUAGE_VERSION),
                maxTextureSize = maxTex.takeIf { it > 0 },
                error = null,
            )
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, ctx)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
    }

    private fun glError(message: String) = GlInfo(null, null, null, null, null, message)

    companion object {
        private const val EGL_OPENGL_ES3_BIT_KHR = 0x40

        val VIDEO_TYPES = listOf(
            MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC,
            MediaFormat.MIMETYPE_VIDEO_VP9, MediaFormat.MIMETYPE_VIDEO_AV1,
        )
        val AUDIO_TYPES = listOf(
            MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_MPEG, MediaFormat.MIMETYPE_AUDIO_FLAC,
            MediaFormat.MIMETYPE_AUDIO_OPUS, MediaFormat.MIMETYPE_AUDIO_VORBIS, MediaFormat.MIMETYPE_AUDIO_RAW,
        )

        fun thermalName(status: Int): String = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "None"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Unknown ($status)"
        }

        private fun hdrName(type: Int): String = when (type) {
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
            Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
            Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
            else -> "type $type"
        }
    }
}
