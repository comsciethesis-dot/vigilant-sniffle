package com.vedit.engine.render.codec

import android.content.ContentResolver
import android.media.MediaCodecInfo.VideoCapabilities.PerformancePoint
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.engine.render.plan.DecodeBudget

/** Whether this device can play a media item's picture and sound, and if not, why (DEV-04). */
data class PlaybackCheck(val pictureProblem: String?, val soundProblem: String?)

/**
 * Runtime codec checks before anything is decoded (DEV-04, CLAUDE.md "Detect, don't assume"): each
 * track's format is matched against this device's decoders with MediaCodecList, and the decode budget
 * is read from the hardware decoders' performance points. Call off the main thread.
 */
class PlaybackSupport(private val resolver: ContentResolver) {
    private val codecs by lazy { MediaCodecList(MediaCodecList.REGULAR_CODECS) }

    fun check(item: MediaItem): PlaybackCheck {
        if (item.type == MediaType.IMAGE) return PlaybackCheck(null, null)
        val extractor = MediaExtractor()
        return try {
            resolver.openFileDescriptor(Uri.parse(item.uri), "r").use { pfd ->
                if (pfd == null) return PlaybackCheck("The file could not be opened.", "The file could not be opened.")
                extractor.setDataSource(pfd.fileDescriptor)
                val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                val video = formats.firstOrNull { it.mime().startsWith("video/") }
                val audio = formats.firstOrNull { it.mime().startsWith("audio/") }
                val picture = if (item.type != MediaType.VIDEO) null else when (video) {
                    null -> "The file has no video track this device can read."
                    else -> problemFor(video)
                }
                val sound = when (audio) {
                    null -> if (item.type == MediaType.AUDIO) "The file has no audio track this device can read." else null
                    else -> problemFor(audio)
                }
                PlaybackCheck(picture, sound)
            }
        } catch (e: Exception) {
            val reason = "The file could not be read for playback: ${e.message ?: e.javaClass.simpleName}"
            PlaybackCheck(if (item.type == MediaType.VIDEO) reason else null, reason)
        } finally {
            extractor.release()
        }
    }

    private fun problemFor(format: MediaFormat): String? {
        if (codecs.findDecoderForFormat(format) != null) return null
        val mime = format.mime()
        val size = if (format.containsKey(MediaFormat.KEY_WIDTH)) " at ${format.getInteger(MediaFormat.KEY_WIDTH)}×${format.getInteger(MediaFormat.KEY_HEIGHT)}" else ""
        val anyDecoder = codecs.codecInfos.any { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
        return if (anyDecoder) "This device's decoders for $mime can't play this file$size (profile, size or rate not supported)."
        else "This device has no decoder for $mime."
    }

    /**
     * The decode budget: the largest standard performance point (pixels per second) that this device's
     * hardware H.264 or HEVC decoders report covering, and at most 4 open decoders (fewer if a
     * decoder allows fewer instances).
     */
    fun measureBudget(): DecodeBudget {
        var best = 0L
        var instances = Int.MAX_VALUE
        for (info in codecs.codecInfos) {
            // Secure decoders only play protected content.
            if (info.isEncoder || !info.isHardwareAccelerated || info.name.endsWith(".secure")) continue
            for (type in info.supportedTypes) {
                if (!type.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) && !type.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true)) continue
                val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull() ?: continue
                instances = minOf(instances, caps.maxSupportedInstances)
                val points = caps.videoCapabilities?.supportedPerformancePoints ?: continue
                for ((candidate, pixels) in STANDARD_POINTS) {
                    if (pixels > best && points.any { it.covers(candidate) }) best = pixels
                }
            }
        }
        if (best == 0L) return DecodeBudget.FALLBACK
        return DecodeBudget(best, minOf(4, instances).coerceAtLeast(1))
    }

    private fun MediaFormat.mime(): String = getString(MediaFormat.KEY_MIME) ?: ""

    private companion object {
        val STANDARD_POINTS: List<Pair<PerformancePoint, Long>> = listOf(
            PerformancePoint.UHD_240 to 3840L * 2160 * 240, PerformancePoint.UHD_120 to 3840L * 2160 * 120,
            PerformancePoint.UHD_60 to 3840L * 2160 * 60, PerformancePoint.UHD_30 to 3840L * 2160 * 30,
            PerformancePoint.FHD_240 to 1920L * 1080 * 240, PerformancePoint.FHD_120 to 1920L * 1080 * 120,
            PerformancePoint.FHD_60 to 1920L * 1080 * 60, PerformancePoint.FHD_30 to 1920L * 1080 * 30,
            PerformancePoint.HD_60 to 1280L * 720 * 60, PerformancePoint.HD_30 to 1280L * 720 * 30,
        )
    }
}
