package com.vedit.core.model.proxy

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import java.security.MessageDigest

/** How large proxy files are (SET-05): the short side of the picture. */
enum class ProxyQuality(val shortSide: Int, val label: String) {
    LOW(540, "540p"),
    STANDARD(720, "720p"),
    HIGH(1080, "1080p"),
}

/** When proxies are made (SET-05). */
enum class ProxyMode(val label: String) {
    /** For videos the decoders can't play several of at once ([Proxies.needed]). */
    AUTOMATIC("Automatic"),
    /** Only when asked from the editor's project menu; existing proxies are still used. */
    MANUAL("Only when I ask"),
    /** Never made and never used: the preview always decodes the original files. */
    OFF("Off"),
}

/** A finished proxy file of one media item: where it is and its picture size (as coded, before rotation). */
data class ProxyRef(val uri: String, val width: Int, val height: Int)

/**
 * Proxy files (PRV-08): smaller H.264 copies of large videos, used only by the editor's preview so it can decode
 * several at once. Export always reads the original files. A proxy keeps every frame of the original with the same
 * timestamps and the same coded orientation, so the preview maps time and rotation exactly as for the original.
 * Pure: sizes, the file name, which videos need one and the size estimate.
 */
object Proxies {
    /** Proxy frames are this many bits per pixel per second at most ([bitrate]). */
    const val BITS_PER_PIXEL = 0.12
    const val MIN_BITRATE = 1_500_000
    const val MAX_BITRATE = 16_000_000
    /** A sync frame every half second, so scrubbing a proxy seeks quickly. */
    const val KEY_FRAME_INTERVAL_S = 0.5f
    /** A video gets a proxy automatically when playing it takes more than this share of the decode budget. */
    const val AUTOMATIC_SHARE = 0.25

    /**
     * The proxy's coded size for a [width]×[height] (coded, before rotation) source: the short side brought down to
     * [quality]'s, the aspect ratio kept, both sides even. Null when the source is not larger than that already.
     */
    fun size(width: Int, height: Int, quality: ProxyQuality): Resolution? {
        val short = minOf(width, height)
        if (width <= 0 || height <= 0 || short <= quality.shortSide) return null
        val k = quality.shortSide.toDouble() / short
        fun even(v: Double) = maxOf(2, (Math.round(v / 2.0) * 2).toInt())
        return Resolution(even(width * k), even(height * k))
    }

    /** The bitrate of a proxy of [size] at [fps] frames per second. */
    fun bitrate(size: Resolution, fps: Double): Int {
        val rate = fps.takeIf { it > 0 } ?: 30.0
        return (size.width.toLong() * size.height * rate * BITS_PER_PIXEL).toLong().coerceIn(MIN_BITRATE.toLong(), MAX_BITRATE.toLong()).toInt()
    }

    /** Expected proxy file size in bytes for [durationUs] (no sound is stored), with 10% for the MP4 index and overshoot. */
    fun estimateBytes(size: Resolution, fps: Double, durationUs: Long): Long =
        (bitrate(size, fps).toDouble() * durationUs / 8_000_000 * 1.1).toLong()

    /**
     * The proxy file's name: derived from the media's [Fingerprint] (so the same file imported into several projects
     * shares one proxy, and a relinked file with other contents never uses a stale one) and the quality.
     */
    fun fileName(fp: Fingerprint, quality: ProxyQuality): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("${fp.sizeBytes}:${fp.durationUs}:${fp.headSha256}:${fp.tailSha256}".toByteArray())
        val hex = md.digest().take(10).joinToString("") { "%02x".format(it) }
        return "$hex-${quality.shortSide}.mp4"
    }

    /** True if [item] is a video that a proxy at [quality] would make smaller. */
    fun helps(item: MediaItem, quality: ProxyQuality): Boolean {
        // Packed-alpha videos (AI-06) are this app's own output, already sized for editing; a proxy would have to keep
        // both halves of every frame, so they get none.
        if (item.type != MediaType.VIDEO || item.metadata.packedAlpha != null) return false
        val m = item.metadata
        return size(m.width ?: 0, m.height ?: 0, quality) != null
    }

    /**
     * Whether [item] gets a proxy in [ProxyMode.AUTOMATIC]: a video larger than the proxy whose decoding takes more
     * than [AUTOMATIC_SHARE] of what the device's decoders manage together ([budgetPixelsPerSecond]), so that at
     * least four such videos, or a transition between two, can play at once from proxies.
     */
    fun needed(item: MediaItem, quality: ProxyQuality, budgetPixelsPerSecond: Long): Boolean {
        if (!helps(item, quality)) return false
        val m = item.metadata
        val fps = m.frameRate?.takeIf { it > 0 } ?: 30.0
        val rate = (m.width ?: 0).toDouble() * (m.height ?: 0) * fps
        return rate > budgetPixelsPerSecond * AUTOMATIC_SHARE
    }
}
