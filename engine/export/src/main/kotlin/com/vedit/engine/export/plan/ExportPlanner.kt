package com.vedit.engine.export.plan

import com.vedit.core.model.Formatting
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.Resolution
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

/** What an export will make: always the project's own size and frame rate, constant frame rate (EXP-01). */
data class ExportPlan(
    val resolution: Resolution,
    val frameRate: FrameRate,
    val durationUs: Long,
    /** Frames 0 until [frameCount]; frame n is shown from `FrameMath.timeOf(n)`. */
    val frameCount: Long,
    val videoBitrate: Int,
    val audioBitrate: Int,
    /** Expected file size from the bitrates and the duration (DEV-03). */
    val estimatedBytes: Long,
    /** Free space needed before starting: see [ExportPlanner.requiredFreeBytes]. */
    val requiredFreeBytes: Long,
)

/**
 * Planning an export before anything is encoded (EXP-01, EXP-05, DEV-03). Pure, so every rule is
 * unit-tested: the bitrate table, the size estimate, the free-space rule and which clips can't be
 * exported and why.
 */
object ExportPlanner {
    const val AUDIO_BITRATE = 192_000
    const val AUDIO_SAMPLE_RATE = 48_000
    const val AUDIO_CHANNELS = 2

    /** One row of the bitrate table: frames of up to [maxPixels], at up to 30 fps and above 30 fps. */
    data class BitrateRow(val label: String, val maxPixels: Long, val upTo30: Int, val above30: Int)

    /**
     * Fixed H.264 bitrates until Milestone 6 brings quality presets (DECISIONS.md). Portrait sizes use
     * the row of the same pixel count (1080×1920 is the 1080p row).
     */
    val BITRATES: List<BitrateRow> = listOf(
        BitrateRow("720p", 1280L * 720, 8_000_000, 12_000_000),
        BitrateRow("1080p", 1920L * 1080, 16_000_000, 24_000_000),
        BitrateRow("1440p", 2560L * 1440, 24_000_000, 36_000_000),
        BitrateRow("2160p", 3840L * 2160, 45_000_000, 68_000_000),
    )

    /** Share added to the estimate for bitrate overshoot and the MP4 index. */
    const val SIZE_MARGIN = 0.10
    /** Left free on the phone after the export, so it never fills the storage. */
    const val RESERVE_BYTES = 256L * 1024 * 1024

    fun videoBitrate(resolution: Resolution, frameRate: FrameRate): Int {
        val pixels = resolution.width.toLong() * resolution.height
        val fast = frameRate.numerator.toLong() > 30L * frameRate.denominator
        val row = BITRATES.firstOrNull { pixels <= it.maxPixels }
        if (row != null) return if (fast) row.above30 else row.upTo30
        // Larger than 4K: scale the top row by the pixel count (the encoder check refuses most of these).
        val top = BITRATES.last()
        val base = if (fast) top.above30 else top.upTo30
        return (base.toLong() * pixels / top.maxPixels).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** File size from the bitrates over [durationUs], rounded up to the byte (no margin). */
    fun estimateBytes(durationUs: Long, videoBitrate: Int, audioBitrate: Int): Long {
        val bits = (videoBitrate.toLong() + audioBitrate) * durationUs
        return (bits + 8_000_000 - 1) / 8_000_000
    }

    /**
     * Free space needed to start (DEV-03): the file is written once to app storage and then copied to
     * the destination, usually on the same phone storage, so twice the estimate plus [SIZE_MARGIN],
     * plus [RESERVE_BYTES] left over.
     */
    fun requiredFreeBytes(estimatedBytes: Long): Long =
        (estimatedBytes * 2 * (1 + SIZE_MARGIN)).toLong() + RESERVE_BYTES

    /** Why the export can't start with [freeBytes] free, or null if there is room. */
    fun storageProblem(plan: ExportPlan, freeBytes: Long): String? {
        if (freeBytes >= plan.requiredFreeBytes) return null
        return "Not enough free space. This export needs about ${Formatting.bytes(plan.requiredFreeBytes)} free " +
            "(a file of about ${Formatting.bytes(plan.estimatedBytes)}, written once to app storage and then copied to the destination, " +
            "and ${Formatting.bytes(RESERVE_BYTES)} kept free), but only ${Formatting.bytes(freeBytes)} is free. Free some space and try again."
    }

    /** The plan for exporting the whole [t] at [settings], or the reason there is nothing to export. */
    fun plan(settings: ProjectSettings, t: Timeline): Result<ExportPlan> {
        val fm = FrameMath(settings.frameRate)
        val duration = t.durationUs
        val frames = fm.frameOf(duration)
        if (duration <= 0 || frames <= 0) return Result.failure(IllegalStateException("Nothing to export: the timeline is empty."))
        val video = videoBitrate(settings.resolution, settings.frameRate)
        val bytes = estimateBytes(fm.timeOf(frames), video, AUDIO_BITRATE)
        return Result.success(ExportPlan(settings.resolution, settings.frameRate, fm.timeOf(frames), frames, video, AUDIO_BITRATE, bytes, requiredFreeBytes(bytes)))
    }

    /**
     * Clips that would be seen or heard but can't be: their media is missing or this device can't decode
     * it ([unavailablePicture], [unavailableSound]: media id to reason). Hidden video tracks and muted
     * audio tracks don't count. An export with any of these is refused, never made without them.
     */
    fun mediaProblems(
        t: Timeline,
        media: Map<String, MediaItem>,
        unavailablePicture: Map<String, String>,
        unavailableSound: Map<String, String>,
    ): List<String> {
        val out = LinkedHashSet<String>()
        for (track in t.tracks) {
            if (track.kind == TrackKind.VIDEO && track.hidden) continue
            if (track.kind == TrackKind.AUDIO && track.muted) continue
            for (clip in track.clips) {
                val item = media[clip.mediaId]
                val name = item?.displayName ?: clip.mediaId
                if (item == null) { out += "\"$name\" is used on the timeline but is not in the project."; continue }
                val reason = if (clip.kind == ClipKind.AUDIO) unavailableSound[clip.mediaId] else unavailablePicture[clip.mediaId]
                if (reason != null) out += "\"$name\" on ${track.name}: ${reason.trim()}"
            }
        }
        return out.toList()
    }
}
