package com.vedit.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType { VIDEO, AUDIO, IMAGE }

/**
 * Where a packed-alpha video (AI-06) keeps its alpha: below the picture (the coded frame is twice as high) or to its
 * right (twice as wide). Both halves are in the coded frame's own orientation, before the file's rotation.
 */
@Serializable
enum class PackedAlpha { BELOW, RIGHT }

/**
 * A reversed copy (VID-15): [fromUs] to [untilUs] of media [mediaId], picture and sound, played backwards. The copy's
 * time r shows the original's time `untilUs − r`.
 */
@Serializable
data class ReversedFrom(val mediaId: String, val fromUs: Long, val untilUs: Long)

/**
 * Technical metadata recorded at import, as reported by the device's own media APIs.
 * Durations are microseconds. Fields the source does not report are null.
 */
@Serializable
data class MediaMetadata(
    /** Container format detected from the file's bytes, for example "MP4", "MOV", "MP3", "PNG". */
    val container: String,
    /** MIME type reported for the file. */
    val mimeType: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val durationUs: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** Display-only frame rate as reported by the container. Never used for timeline maths. */
    val frameRate: Double? = null,
    /** Clockwise rotation in degrees the player must apply (0, 90, 180, 270). */
    val rotationDegrees: Int = 0,
    val bitrate: Int? = null,
    val audioSampleRate: Int? = null,
    val audioChannels: Int? = null,
    val sizeBytes: Long,
    /** True if the source uses an HDR transfer (PQ/HLG) or an HDR profile. */
    val isHdr: Boolean = false,
    /** Non-fatal issues found at import, for example an audio track the device cannot decode. */
    val warnings: List<String> = emptyList(),
    /**
     * A video this app wrote with its own transparency (AI-06, schema v14): each coded frame holds the picture and,
     * beside it, its alpha as grey. [width] and [height] are then the picture's part alone. Null for every other file.
     */
    val packedAlpha: PackedAlpha? = null,
    /** A reversed copy this app wrote (VID-15, schema v16): which media, and which part of it, played backwards. */
    val reversedFrom: ReversedFrom? = null,
) {
    companion object {
        /** Ends the import warning for a video whose sound this device cannot decode. */
        const val SOUND_UNUSABLE_SUFFIX = "The video can be used without its sound."
    }
}

/**
 * Identity of a media file used for duplicate detection and relinking:
 * size, duration, and SHA-256 of the first and last mebibyte.
 */
@Serializable
data class Fingerprint(
    val sizeBytes: Long,
    val durationUs: Long?,
    val headSha256: String,
    val tailSha256: String,
) {
    fun matches(other: Fingerprint): Boolean = mismatches(other).isEmpty()

    /** Human-readable differences between this fingerprint and [other]; empty if they match. */
    fun mismatches(other: Fingerprint): List<FingerprintMismatch> = buildList {
        if (sizeBytes != other.sizeBytes) add(FingerprintMismatch.Size(sizeBytes, other.sizeBytes))
        if (durationUs != other.durationUs) add(FingerprintMismatch.Duration(durationUs, other.durationUs))
        if (headSha256 != other.headSha256 || tailSha256 != other.tailSha256) add(FingerprintMismatch.Content)
    }

    companion object {
        const val SAMPLE_BYTES: Int = 1024 * 1024
    }
}

sealed interface FingerprintMismatch {
    data class Size(val expected: Long, val actual: Long) : FingerprintMismatch
    data class Duration(val expectedUs: Long?, val actualUs: Long?) : FingerprintMismatch
    data object Content : FingerprintMismatch
}

/** A media file referenced by a project. The file itself is never copied or modified. */
@Serializable
data class MediaItem(
    val id: String,
    /** Persisted Storage Access Framework URI. */
    val uri: String,
    val displayName: String,
    val type: MediaType,
    val metadata: MediaMetadata,
    val fingerprint: Fingerprint,
    val importedAtMs: Long,
    val favorite: Boolean = false,
    /** Media bin this item is in, or null for none. */
    val binId: String? = null,
) {
    /** True if this item has sound the device can decode: audio files, and videos with a decodable audio track. */
    val hasUsableAudio: Boolean
        get() = when (type) {
            MediaType.AUDIO -> true
            MediaType.IMAGE -> false
            MediaType.VIDEO -> metadata.audioCodec != null && metadata.warnings.none { it.endsWith(MediaMetadata.SOUND_UNUSABLE_SUFFIX) }
        }
}

/** A named folder for organising media within a project. */
@Serializable
data class MediaBin(val id: String, val name: String)
