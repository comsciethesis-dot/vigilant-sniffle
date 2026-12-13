package com.vedit.engine.export.plan

import com.vedit.core.model.ExportFormat
import com.vedit.core.model.ExportOptions
import com.vedit.core.model.ExportRangeKind
import com.vedit.core.model.ExportQuality
import com.vedit.core.model.ExportResolution
import com.vedit.core.model.Formatting
import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.Resolution
import com.vedit.core.model.VideoCodec
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.TrackKind

/**
 * What an export will make (EXP-01, EXP-06, EXP-07, EXP-09): [resolution] at [frameRate], constant frame
 * rate. Output frame n is shown from `FrameMath(frameRate).timeOf(n)` and shows the timeline frame
 * [FrameRateConversion.timelineTimeFor] picks (the nearest one, no blending).
 */
data class ExportPlan(
    val resolution: Resolution,
    val frameRate: FrameRate,
    /** The project's own frame rate, which the timeline's frames are on. */
    val timelineRate: FrameRate,
    val durationUs: Long,
    /** Output frames 0 until [frameCount]. */
    val frameCount: Long,
    /** The last timeline frame of the exported range, counted from [startFrame]: output frames never show anything later. */
    val lastTimelineFrame: Long,
    val videoBitrate: Int,
    val audioBitrate: Int,
    /** How [videoBitrate] was chosen, for the sheet ("Auto: matches …"). */
    val bitrateNote: String,
    /** Expected file size from the bitrates and the duration (DEV-03, EXP-09). */
    val estimatedBytes: Long,
    /** Free space needed before starting: see [ExportPlanner.requiredFreeBytes]. */
    val requiredFreeBytes: Long,
    /** The video codec (EXP-08). */
    val codec: VideoCodec = VideoCodec.H264,
    /** Video, or the sound alone (EXP-13). */
    val format: ExportFormat = ExportFormat.MP4,
    /** The timeline frame output frame 0 starts on (EXP-12); 0 for the whole timeline. */
    val startFrame: Long = 0,
    /** The timeline time of [startFrame]. */
    val startUs: Long = 0,
)

/**
 * Planning an export before anything is encoded (EXP-01, EXP-05, EXP-06, EXP-07, EXP-09, DEV-03). Pure,
 * so every rule is unit-tested: output sizes, bitrates ([ExportBitrates]), the size estimate, the
 * free-space rule and which clips can't be exported and why.
 */
object ExportPlanner {
    const val AUDIO_BITRATE = 192_000
    const val AUDIO_SAMPLE_RATE = 48_000
    const val AUDIO_CHANNELS = 2

    /** Share added to the estimate for bitrate overshoot and the MP4 index. */
    const val SIZE_MARGIN = 0.10
    /** Left free on the phone after the export, so it never fills the storage. */
    const val RESERVE_BYTES = 256L * 1024 * 1024

    /**
     * The output frame size for [res] on [settings]' canvas: the class's short side at the project's
     * aspect ratio (1080p at 9:16 is 1080×1920). The project's own class gives exactly its own size.
     */
    fun outputSize(settings: ProjectSettings, res: ExportResolution): Resolution =
        if (res.shortSide == settings.resolution.shortSide) settings.resolution
        else Resolution.forAspect(settings.aspectRatio, res.shortSide)

    /** The Standard-table bitrate (the Milestone 2 Part C table). */
    fun videoBitrate(resolution: Resolution, frameRate: FrameRate): Int =
        ExportBitrates.table(ExportQuality.STANDARD, resolution, frameRate)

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

    /** Default options: the project's own size and rate, Standard quality (the Part C behaviour). */
    fun projectOptions(settings: ProjectSettings, quality: ExportQuality = ExportQuality.STANDARD): ExportOptions =
        ExportOptions(ExportResolution.nearest(settings.resolution.shortSide), settings.frameRate, quality)

    /**
     * The plan for exporting the whole [t] of a project with [settings] using [options]; [media] gives
     * Auto quality its sources. Fails with the reason when there is nothing to export.
     */
    fun plan(
        settings: ProjectSettings,
        t: Timeline,
        options: ExportOptions = projectOptions(settings),
        media: Map<String, MediaItem> = emptyMap(),
        /** Clips selected in the editor, for [ExportRangeKind.SELECTION]. */
        selection: Collection<String> = emptyList(),
    ): Result<ExportPlan> {
        val timelineFm = FrameMath(settings.frameRate)
        val timelineFrames = timelineFm.frameOf(t.durationUs)
        if (t.durationUs <= 0 || timelineFrames <= 0) return Result.failure(IllegalStateException("Nothing to export: the timeline is empty."))
        val (startFrame, endFrame) = ExportRanges.frames(t, timelineFm, options.range, selection).getOrElse { return Result.failure(it) }
        val rangeFrames = endFrame - startFrame
        val duration = timelineFm.timeOf(endFrame) - timelineFm.timeOf(startFrame)
        val out = FrameMath(options.frameRate)
        val frames = FrameRateConversion.outputFrameCount(duration, out)
        val size = outputSize(settings, options.resolution)
        val audioOnly = options.format.audioOnly
        val bitrate = if (audioOnly) BitrateChoice(0, "") else ExportBitrates.choose(options.quality, size, options.frameRate, ExportBitrates.sources(t, media), options.codec)
        val audioBits = when (options.format) {
            ExportFormat.WAV -> AUDIO_SAMPLE_RATE * AUDIO_CHANNELS * 16
            else -> AUDIO_BITRATE
        }
        val outDuration = if (audioOnly) duration else out.timeOf(frames)
        val bytes = estimateBytes(outDuration, bitrate.bitsPerSecond, audioBits)
        return Result.success(
            ExportPlan(
                size, options.frameRate, settings.frameRate, outDuration, frames, rangeFrames - 1,
                bitrate.bitsPerSecond, audioBits, bitrate.explanation, bytes, requiredFreeBytes(bytes), options.codec,
                options.format, startFrame, timelineFm.timeOf(startFrame),
            ),
        )
    }

    /**
     * "Your clips are 720p; exporting larger won't add detail." when [res] is larger than the largest
     * video or photo on visible tracks (by short side, as shown after rotation), else null.
     */
    fun detailNote(res: ExportResolution, t: Timeline, media: Map<String, MediaItem>): String? {
        val ids = t.tracks.filter { it.kind == TrackKind.VIDEO && !it.hidden }.flatMap { tr -> tr.clips.map { it.mediaId } }.toSet()
        val largest = ids.mapNotNull { media[it] }.mapNotNull { m ->
            val w = m.metadata.width ?: return@mapNotNull null
            val h = m.metadata.height ?: return@mapNotNull null
            minOf(w, h)
        }.maxOrNull() ?: return null
        if (res.shortSide <= largest) return null
        return "Your clips are ${classLabel(largest)}; exporting larger won't add detail."
    }

    /** "720p", "1080p", "2K", "4K" when [shortSide] is within 2% of a class, else for example "480p". */
    fun classLabel(shortSide: Int): String {
        val near = ExportResolution.entries.firstOrNull { kotlin.math.abs(it.shortSide - shortSide) * 50 <= it.shortSide }
        return when (near) {
            null -> "${shortSide}p"
            ExportResolution.P1440, ExportResolution.P2160 -> "${near.label} (${near.shortSide}p)"
            else -> near.label
        }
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
            if (track.kind.isVisual && track.hidden) continue
            if (track.kind == TrackKind.AUDIO && track.muted) continue
            // Text and cues use no media; a missing font fails the frame with its reason (TXT-02).
            if (track.kind.isText) continue
            for (clip in track.clips) {
                // A colour clip (PRJ-23) has no media: it is drawn from its colour.
                if (clip.kind == ClipKind.COLOR) continue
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
