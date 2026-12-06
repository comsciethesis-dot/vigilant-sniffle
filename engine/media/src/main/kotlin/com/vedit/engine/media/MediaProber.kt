package com.vedit.engine.media

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import androidx.exifinterface.media.ExifInterface
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.VLog
import java.io.FileDescriptor
import java.io.IOException

/**
 * Inspects a picked file with the device's own media stack (MED-02, MED-03, MED-04): sniffs the real
 * container from its bytes, reads track formats with [MediaExtractor], checks that this device has a
 * decoder for them, and fingerprints the file. Never reads the whole file.
 */
class MediaProber(private val resolver: ContentResolver) {

    fun probe(uri: Uri): ProbeResult {
        val name = displayName(uri)
        val pfd = try {
            resolver.openFileDescriptor(uri, "r")
        } catch (e: Exception) {
            return ProbeResult.Unsupported(name, "The file could not be opened: ${e.message ?: e.javaClass.simpleName}")
        } ?: return ProbeResult.Unsupported(name, "The file could not be opened.")
        return pfd.use { probe(name, it, resolver.getType(uri)) }
    }

    private fun probe(name: String, pfd: ParcelFileDescriptor, reportedMime: String?): ProbeResult {
        val fd = pfd.fileDescriptor
        val size = pfd.statSize
        if (size <= 0L) return ProbeResult.Unsupported(name, if (size == 0L) "The file is empty." else "The file size cannot be determined.")
        val header = ByteArray(minOf(ContainerSniffer.HEADER_BYTES.toLong(), size).toInt())
        val headerRead = try { preadFully(fd, header, 0) } catch (e: IOException) {
            return ProbeResult.Unsupported(name, "The file could not be read: ${e.message}")
        }
        val container = ContainerSniffer.sniff(header.copyOf(headerRead))
            ?: return ProbeResult.Unsupported(
                name,
                "Unrecognised file format (starts with ${ContainerSniffer.hex(header)}). " +
                    "Supported formats: ${Container.SUPPORTED_LABELS}.",
            )
        if (!container.supported) {
            return ProbeResult.Unsupported(
                name,
                "${container.label} files are not supported. Supported formats: ${Container.SUPPORTED_LABELS}.",
            )
        }
        return try {
            if (container.kind == MediaType.IMAGE) probeImage(name, fd, size, container, reportedMime)
            else probeAudioVideo(name, fd, size, container, reportedMime)
        } catch (e: IOException) {
            VLog.w(TAG, "Probe failed for $name", e)
            ProbeResult.Unsupported(name, "The file could not be read: ${e.message}")
        }
    }

    private fun probeImage(name: String, fd: FileDescriptor, size: Long, container: Container, reportedMime: String?): ProbeResult {
        Os.lseek(fd, 0, android.system.OsConstants.SEEK_SET)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFileDescriptor(fd, null, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return ProbeResult.Unsupported(name, "This device could not decode the ${container.label} image.")
        }
        val rotation = try {
            Os.lseek(fd, 0, android.system.OsConstants.SEEK_SET)
            if (container == Container.PNG) 0 else ExifInterface(fd).rotationDegrees
        } catch (_: Exception) {
            0
        }
        val warnings = mutableListOf<String>()
        val hdr = container == Container.JPEG && hasGainmap(fd)
        if (hdr) warnings += "Ultra HDR photo: the editor uses its standard (SDR) image; the HDR gain map is not applied."
        val metadata = MediaMetadata(
            container = container.label,
            mimeType = bounds.outMimeType ?: reportedMime,
            width = bounds.outWidth,
            height = bounds.outHeight,
            rotationDegrees = rotation,
            sizeBytes = size,
            isHdr = hdr,
            warnings = warnings,
        )
        val fingerprint = Fingerprinter.fingerprint(reader(fd), size, null)
        return ProbeResult.Supported(name, MediaType.IMAGE, metadata, fingerprint)
    }

    private fun hasGainmap(fd: FileDescriptor): Boolean = try {
        Os.lseek(fd, 0, android.system.OsConstants.SEEK_SET)
        val opts = BitmapFactory.Options().apply { inSampleSize = 16 }
        val bmp = BitmapFactory.decodeFileDescriptor(fd, null, opts)
        (bmp?.hasGainmap() == true).also { bmp?.recycle() }
    } catch (_: Exception) {
        false
    }

    private fun probeAudioVideo(name: String, fd: FileDescriptor, size: Long, container: Container, reportedMime: String?): ProbeResult {
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(fd, 0, size)
            } catch (e: Exception) {
                return ProbeResult.Unsupported(name, "The device could not read this ${container.label} file (${e.message ?: "unknown error"}). It may be damaged.")
            }
            var video: MediaFormat? = null
            var audio: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (video == null && mime.startsWith("video/")) video = f
                if (audio == null && mime.startsWith("audio/")) audio = f
            }
            if (video == null && audio == null) {
                return ProbeResult.Unsupported(name, "The ${container.label} file contains no audio or video tracks.")
            }
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val warnings = mutableListOf<String>()
            video?.let { v ->
                decoderProblem(codecs, v)?.let { return ProbeResult.Unsupported(name, it) }
            }
            audio?.let { a ->
                decoderProblem(codecs, a)?.let { problem ->
                    if (video == null) return ProbeResult.Unsupported(name, problem)
                    warnings += "$problem The video can be used without its sound."
                }
            }
            val retrieved = retrieve(fd, size)
            val main = video ?: audio!!
            val durationUs = main.longOrNull(MediaFormat.KEY_DURATION)?.takeIf { it > 0 }
                ?: retrieved.durationMs?.let { it * 1000 }
                ?: return ProbeResult.Unsupported(name, "The ${container.label} file does not report a duration, so it cannot be edited.")

            val videoMime = video?.getString(MediaFormat.KEY_MIME)
            val profile = video?.intOrNull(MediaFormat.KEY_PROFILE)
            val transfer = video?.intOrNull(MediaFormat.KEY_COLOR_TRANSFER) ?: retrieved.colorTransfer
            val isHdr = video != null && (
                transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG ||
                    CodecNames.isHdrProfile(videoMime, profile)
                )
            if (isHdr) warnings += "HDR video: Milestone 1 records it; the 8-bit SDR editing pipeline will flag it when it is used."
            val audioMime = audio?.getString(MediaFormat.KEY_MIME)
            val refined = if ((container == Container.MP3) && audioMime == MediaFormat.MIMETYPE_AUDIO_AAC) Container.AAC else container
            val videoCodec = videoMime?.let { m ->
                listOfNotNull(CodecNames.of(m), CodecNames.profile(m, profile)).joinToString(" ")
            }
            val metadata = MediaMetadata(
                container = refined.label,
                mimeType = retrieved.mimeType ?: reportedMime,
                videoCodec = videoCodec,
                audioCodec = audioMime?.let { CodecNames.of(it) },
                durationUs = durationUs,
                width = video?.intOrNull(MediaFormat.KEY_WIDTH),
                height = video?.intOrNull(MediaFormat.KEY_HEIGHT),
                frameRate = video?.numberOrNull(MediaFormat.KEY_FRAME_RATE)?.toDouble()?.takeIf { it > 0 }
                    ?: retrieved.frameRate,
                rotationDegrees = normaliseRotation(video?.intOrNull(MediaFormat.KEY_ROTATION) ?: retrieved.rotation ?: 0),
                bitrate = retrieved.bitrate ?: main.intOrNull(MediaFormat.KEY_BIT_RATE),
                audioSampleRate = audio?.intOrNull(MediaFormat.KEY_SAMPLE_RATE),
                audioChannels = audio?.intOrNull(MediaFormat.KEY_CHANNEL_COUNT),
                sizeBytes = size,
                isHdr = isHdr,
                warnings = warnings,
            )
            val type = if (video != null) MediaType.VIDEO else MediaType.AUDIO
            val fingerprint = Fingerprinter.fingerprint(reader(fd), size, durationUs)
            return ProbeResult.Supported(name, type, metadata, fingerprint)
        } finally {
            extractor.release()
        }
    }

    /** Null if this device has a decoder for [format], otherwise the specific reason it cannot be decoded. */
    private fun decoderProblem(codecs: MediaCodecList, format: MediaFormat): String? {
        val mime = format.getString(MediaFormat.KEY_MIME)
        val found = try { codecs.findDecoderForFormat(format) } catch (_: Exception) { null }
        if (found != null) return null
        val anyForMime = codecs.codecInfos.any { info -> !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
        val what = buildString {
            append(CodecNames.of(mime))
            CodecNames.profile(mime, format.intOrNull(MediaFormat.KEY_PROFILE))?.let { append(" ").append(it) }
            val w = format.intOrNull(MediaFormat.KEY_WIDTH)
            val h = format.intOrNull(MediaFormat.KEY_HEIGHT)
            if (w != null && h != null) append(" at ${w}×$h")
        }
        return if (anyForMime) {
            "This device's ${CodecNames.of(mime)} decoders cannot play this stream ($what)."
        } else {
            "This device has no decoder for $what."
        }
    }

    private class Retrieved(
        val durationMs: Long?, val mimeType: String?, val bitrate: Int?, val rotation: Int?,
        val frameRate: Double?, val colorTransfer: Int?,
    )

    private fun retrieve(fd: FileDescriptor, size: Long): Retrieved {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(fd, 0, size)
            fun s(key: Int) = r.extractMetadata(key)
            Retrieved(
                durationMs = s(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
                mimeType = s(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),
                bitrate = s(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull(),
                rotation = s(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull(),
                frameRate = s(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull(),
                colorTransfer = s(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull(),
            )
        } catch (e: Exception) {
            VLog.w(TAG, "MediaMetadataRetriever failed: ${e.message}")
            Retrieved(null, null, null, null, null, null)
        } finally {
            r.release()
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString()
    }

    companion object {
        private const val TAG = "MediaProber"

        fun normaliseRotation(degrees: Int): Int = ((degrees % 360) + 360) % 360

        fun reader(fd: FileDescriptor) = Fingerprinter.PositionalReader { offset, buffer, length ->
            try {
                val n = Os.pread(fd, buffer, 0, length, offset)
                if (n == 0) -1 else n
            } catch (e: ErrnoException) {
                throw IOException(e.message, e)
            }
        }

        fun preadFully(fd: FileDescriptor, buffer: ByteArray, offset: Long): Int {
            var total = 0
            val r = reader(fd)
            while (total < buffer.size) {
                val chunk = ByteArray(buffer.size - total)
                val n = r.read(offset + total, chunk, chunk.size)
                if (n <= 0) break
                System.arraycopy(chunk, 0, buffer, total, n)
                total += n
            }
            return total
        }
    }
}

private fun MediaFormat.intOrNull(key: String): Int? =
    if (containsKey(key)) try { getInteger(key) } catch (_: Exception) { getNumber(key)?.toInt() } else null

private fun MediaFormat.longOrNull(key: String): Long? =
    if (containsKey(key)) try { getLong(key) } catch (_: Exception) { getNumber(key)?.toLong() } else null

private fun MediaFormat.numberOrNull(key: String): Number? =
    if (containsKey(key)) try { getNumber(key) } catch (_: Exception) { null } else null
