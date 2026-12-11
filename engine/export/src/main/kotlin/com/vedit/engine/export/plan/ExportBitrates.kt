package com.vedit.engine.export.plan

import com.vedit.core.model.ExportQuality
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind
import kotlin.math.pow
import kotlin.math.roundToLong

/** A video on the timeline, as Auto quality sees it. */
data class SourceVideo(
    val mediaId: String,
    val name: String,
    val width: Int,
    val height: Int,
    val fps: Double?,
    val videoBitrate: Long,
    /** Coded with HEVC, VP9 or AV1, which need about [VideoCodec.HEVC_BITRATE_SHARE] of H.264's bitrate. */
    val efficientCodec: Boolean = false,
)

/** The chosen H.264 bitrate and, for the sheet, how it was arrived at. */
data class BitrateChoice(val bitsPerSecond: Int, val explanation: String)

/**
 * H.264 bitrates for export (EXP-09). Pure, so the tables and the Auto formula are unit-tested; both are
 * logged in DECISIONS.md (2026-12-08, "Export quality").
 *
 * Smaller, Standard and High are fixed tables by resolution class, at up to 30 fps and above 30 fps,
 * for a 16:9 frame of that class; other shapes scale by their pixel count (9:16 is the same row, 1:1 less,
 * 21:9 more). Standard is the Milestone 2 Part C table.
 *
 * Auto follows the sources: the video on a visible track with the highest video bitrate, scaled to the
 * output by (output pixels ÷ source pixels)^0.75 × (output fps ÷ source fps)^0.5, then clamped between
 * [AUTO_MIN_BITS_PER_PIXEL] × pixels × fps (at least [AUTO_FLOOR]) and the High table. Re-exporting an
 * unedited clip at its own size and rate therefore keeps its bitrate, and so about its file size.
 * A source's video bitrate is its container bitrate, less [ASSUMED_SOURCE_AUDIO] when it has sound
 * (the device reports one bitrate for the whole file).
 */
object ExportBitrates {
    /** Mbps × 1000 (kbps) by class short side: ≤30 fps to >30 fps. */
    private val SMALLER = mapOf(720 to (4_000 to 6_000), 1080 to (8_000 to 12_000), 1440 to (12_000 to 18_000), 2160 to (22_000 to 34_000))
    private val STANDARD = mapOf(720 to (8_000 to 12_000), 1080 to (16_000 to 24_000), 1440 to (24_000 to 36_000), 2160 to (45_000 to 68_000))
    private val HIGH = mapOf(720 to (12_000 to 18_000), 1080 to (24_000 to 36_000), 1440 to (36_000 to 54_000), 2160 to (68_000 to 100_000))

    const val ASSUMED_SOURCE_AUDIO = 128_000L
    const val AUTO_MIN_BITS_PER_PIXEL = 0.01
    const val AUTO_FLOOR = 300_000L
    const val PIXEL_EXPONENT = 0.75
    const val RATE_EXPONENT = 0.5

    /** The fixed-table bitrate for [quality] (not Auto) at [size] and [rate]. */
    fun table(quality: ExportQuality, size: Resolution, rate: FrameRate): Int {
        val rows = when (quality) {
            ExportQuality.SMALLER -> SMALLER
            ExportQuality.STANDARD, ExportQuality.AUTO -> STANDARD
            ExportQuality.HIGH -> HIGH
        }
        val shortSide = rows.keys.minWith(compareBy<Int> { kotlin.math.abs(it - size.shortSide) }.thenByDescending { it })
        val (upTo30, above30) = rows.getValue(shortSide)
        val kbps = if (fast(rate)) above30 else upTo30
        // Scale by pixels relative to the 16:9 frame of the class (portrait has the same pixel count).
        val reference = shortSide.toLong() * (shortSide * 16L / 9)
        val pixels = size.width.toLong() * size.height
        return (kbps * 1000L * pixels / reference).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /**
     * The bitrate for [quality] at [size] and [rate] in [codec], given the timeline's [sources] (for Auto). HEVC
     * (EXP-08) gets [VideoCodec.HEVC_BITRATE_SHARE] of every H.264 figure; Auto first converts an HEVC, VP9 or AV1
     * source's bitrate to what H.264 would need.
     */
    fun choose(quality: ExportQuality, size: Resolution, rate: FrameRate, sources: List<SourceVideo>, codec: VideoCodec = VideoCodec.H264): BitrateChoice {
        val k = if (codec == VideoCodec.HEVC) VideoCodec.HEVC_BITRATE_SHARE else 1.0
        fun out(h264: Double) = (h264 * k).roundToLong().toInt()
        fun text(b: Int) = "${mbps(b)} Mbps" + if (codec == VideoCodec.HEVC) " in HEVC" else ""
        if (quality != ExportQuality.AUTO) {
            val b = out(table(quality, size, rate).toDouble())
            return BitrateChoice(b, "${quality.label}: ${text(b)}")
        }
        val top = sources.maxByOrNull { it.h264Bitrate() }
            ?: return out(table(ExportQuality.STANDARD, size, rate).toDouble()).let { BitrateChoice(it, "Auto: no video clips, so Standard (${text(it)})") }
        val outPixels = size.width.toDouble() * size.height
        val outFps = rate.approximateFps
        val pixelRatio = outPixels / (top.width.toDouble() * top.height)
        val rateRatio = top.fps?.takeIf { it > 0 }?.let { outFps / it } ?: 1.0
        val scaled = top.h264Bitrate() * pixelRatio.pow(PIXEL_EXPONENT) * rateRatio.pow(RATE_EXPONENT)
        val min = maxOf(AUTO_FLOOR.toDouble(), AUTO_MIN_BITS_PER_PIXEL * outPixels * outFps)
        val max = table(ExportQuality.HIGH, size, rate).toDouble()
        val b = out(scaled.coerceIn(min, max))
        return BitrateChoice(b, "Auto: matches \"${top.name}\" (${text(b)})")
    }

    /**
     * Videos seen in the export: clips on visible video tracks whose media reports a size and a bitrate
     * (or a file size and duration to work one out from).
     */
    fun sources(t: Timeline, media: Map<String, MediaItem>): List<SourceVideo> {
        val ids = t.tracks.filter { it.kind == TrackKind.VIDEO && !it.hidden }
            .flatMap { track -> track.clips.filter { it.kind == ClipKind.VIDEO }.map { it.mediaId } }.toSet()
        return ids.mapNotNull { id -> media[id]?.let(::sourceOf) }
    }

    /** [item] as a [SourceVideo], or null if it isn't a video or its size or bitrate isn't known. */
    fun sourceOf(item: MediaItem): SourceVideo? {
        if (item.type != MediaType.VIDEO) return null
        val m = item.metadata
        val w = m.width?.takeIf { it > 0 } ?: return null
        val h = m.height?.takeIf { it > 0 } ?: return null
        val total = m.bitrate?.toLong()?.takeIf { it > 0 }
            ?: m.durationUs?.takeIf { it > 0 }?.let { m.sizeBytes * 8 * 1_000_000 / it }
            ?: return null
        val video = if (item.hasUsableAudio || m.audioCodec != null) maxOf(total - ASSUMED_SOURCE_AUDIO, total / 2) else total
        val codec = m.videoCodec.orEmpty().uppercase()
        return SourceVideo(item.id, item.displayName, w, h, m.frameRate, video, codec.startsWith("HEVC") || codec.startsWith("VP9") || codec.startsWith("AV1"))
    }

    private fun SourceVideo.h264Bitrate(): Double = if (efficientCodec) videoBitrate / VideoCodec.HEVC_BITRATE_SHARE else videoBitrate.toDouble()

    private fun fast(rate: FrameRate) = rate.numerator.toLong() > 30L * rate.denominator

    fun mbps(bits: Int): String {
        val tenths = (bits + 50_000) / 100_000
        return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    }
}
