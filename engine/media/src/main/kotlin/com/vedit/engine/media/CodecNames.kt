package com.vedit.engine.media

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat

/** Readable names for codec MIME types and profiles, for metadata and error messages. */
object CodecNames {
    fun of(mime: String?): String = when (mime) {
        MediaFormat.MIMETYPE_VIDEO_AVC -> "H.264"
        MediaFormat.MIMETYPE_VIDEO_HEVC -> "HEVC"
        MediaFormat.MIMETYPE_VIDEO_VP8 -> "VP8"
        MediaFormat.MIMETYPE_VIDEO_VP9 -> "VP9"
        MediaFormat.MIMETYPE_VIDEO_AV1 -> "AV1"
        MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION -> "Dolby Vision"
        MediaFormat.MIMETYPE_VIDEO_MPEG4 -> "MPEG-4 Part 2"
        MediaFormat.MIMETYPE_VIDEO_H263 -> "H.263"
        MediaFormat.MIMETYPE_VIDEO_MPEG2 -> "MPEG-2"
        MediaFormat.MIMETYPE_AUDIO_AAC -> "AAC"
        MediaFormat.MIMETYPE_AUDIO_MPEG -> "MP3"
        MediaFormat.MIMETYPE_AUDIO_FLAC -> "FLAC"
        MediaFormat.MIMETYPE_AUDIO_OPUS -> "Opus"
        MediaFormat.MIMETYPE_AUDIO_VORBIS -> "Vorbis"
        MediaFormat.MIMETYPE_AUDIO_RAW -> "PCM"
        MediaFormat.MIMETYPE_AUDIO_AC3 -> "AC-3"
        MediaFormat.MIMETYPE_AUDIO_EAC3 -> "E-AC-3"
        MediaFormat.MIMETYPE_AUDIO_AC4 -> "AC-4"
        MediaFormat.MIMETYPE_AUDIO_DTS -> "DTS"
        MediaFormat.MIMETYPE_AUDIO_AMR_NB -> "AMR-NB"
        MediaFormat.MIMETYPE_AUDIO_AMR_WB -> "AMR-WB"
        MediaFormat.MIMETYPE_AUDIO_G711_ALAW -> "G.711 A-law"
        MediaFormat.MIMETYPE_AUDIO_G711_MLAW -> "G.711 µ-law"
        null -> "unknown"
        else -> mime
    }

    /** Profile name for codecs where it matters for decode support and HDR. */
    fun profile(mime: String?, profile: Int?): String? {
        if (profile == null) return null
        return when (mime) {
            MediaFormat.MIMETYPE_VIDEO_AVC -> when (profile) {
                CodecProfileLevel.AVCProfileBaseline -> "Baseline"
                CodecProfileLevel.AVCProfileConstrainedBaseline -> "Constrained Baseline"
                CodecProfileLevel.AVCProfileMain -> "Main"
                CodecProfileLevel.AVCProfileHigh -> "High"
                CodecProfileLevel.AVCProfileConstrainedHigh -> "Constrained High"
                CodecProfileLevel.AVCProfileHigh10 -> "High 10"
                CodecProfileLevel.AVCProfileHigh422 -> "High 4:2:2"
                CodecProfileLevel.AVCProfileHigh444 -> "High 4:4:4"
                else -> "profile $profile"
            }
            MediaFormat.MIMETYPE_VIDEO_HEVC -> when (profile) {
                CodecProfileLevel.HEVCProfileMain -> "Main"
                CodecProfileLevel.HEVCProfileMain10 -> "Main 10"
                CodecProfileLevel.HEVCProfileMain10HDR10 -> "Main 10 HDR10"
                CodecProfileLevel.HEVCProfileMain10HDR10Plus -> "Main 10 HDR10+"
                CodecProfileLevel.HEVCProfileMainStill -> "Main Still"
                else -> "profile $profile"
            }
            MediaFormat.MIMETYPE_VIDEO_VP9 -> when (profile) {
                CodecProfileLevel.VP9Profile0 -> "Profile 0"
                CodecProfileLevel.VP9Profile1 -> "Profile 1"
                CodecProfileLevel.VP9Profile2 -> "Profile 2"
                CodecProfileLevel.VP9Profile3 -> "Profile 3"
                CodecProfileLevel.VP9Profile2HDR, CodecProfileLevel.VP9Profile2HDR10Plus -> "Profile 2 HDR"
                CodecProfileLevel.VP9Profile3HDR, CodecProfileLevel.VP9Profile3HDR10Plus -> "Profile 3 HDR"
                else -> "profile $profile"
            }
            MediaFormat.MIMETYPE_VIDEO_AV1 -> when (profile) {
                CodecProfileLevel.AV1ProfileMain8 -> "Main 8-bit"
                CodecProfileLevel.AV1ProfileMain10 -> "Main 10-bit"
                CodecProfileLevel.AV1ProfileMain10HDR10 -> "Main 10 HDR10"
                CodecProfileLevel.AV1ProfileMain10HDR10Plus -> "Main 10 HDR10+"
                else -> "profile $profile"
            }
            else -> null
        }
    }

    /** True if the profile itself implies HDR (10-bit HDR10/HDR10+ variants). */
    fun isHdrProfile(mime: String?, profile: Int?): Boolean = when (mime) {
        MediaFormat.MIMETYPE_VIDEO_HEVC -> profile == CodecProfileLevel.HEVCProfileMain10HDR10 ||
            profile == CodecProfileLevel.HEVCProfileMain10HDR10Plus
        MediaFormat.MIMETYPE_VIDEO_VP9 -> profile in setOf(
            CodecProfileLevel.VP9Profile2HDR, CodecProfileLevel.VP9Profile3HDR,
            CodecProfileLevel.VP9Profile2HDR10Plus, CodecProfileLevel.VP9Profile3HDR10Plus,
        )
        MediaFormat.MIMETYPE_VIDEO_AV1 -> profile == CodecProfileLevel.AV1ProfileMain10HDR10 ||
            profile == CodecProfileLevel.AV1ProfileMain10HDR10Plus
        MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION -> true
        else -> false
    }
}
