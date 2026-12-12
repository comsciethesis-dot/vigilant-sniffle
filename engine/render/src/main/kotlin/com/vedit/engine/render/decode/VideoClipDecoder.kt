package com.vedit.engine.render.decode

import android.content.ContentResolver
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.os.Handler
import android.os.ParcelFileDescriptor
import android.view.Surface
import com.vedit.core.model.perf.CodecPreference
import com.vedit.engine.render.codec.DecoderChoice
import com.vedit.engine.render.plan.TexCoords
import java.io.IOException

/** How a decoded frame must be converted to SDR. */
enum class Transfer(val shaderValue: Int) { SDR(0), PQ(1), HLG(2) }

/**
 * Hardware decoding of one clip's video into an OpenGL texture (PRV-01, PRV-03): MediaExtractor feeds
 * MediaCodec, which renders into a SurfaceTexture. [frameAt] shows exactly the frame whose timestamp is
 * the latest one not after the requested source time, seeking to the previous sync frame and decoding
 * forward when needed. Runs on the GL thread; frame-available callbacks arrive on [callbacks].
 */
class VideoClipDecoder(resolver: ContentResolver, uri: Uri, callbacks: Handler) : AutoCloseable {
    private val pfd: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The file could not be opened.")
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    val texture: Int
    private val surfaceTexture: SurfaceTexture
    private val surface: Surface
    private val lock = Object()
    private var frameAvailable = false

    val transfer: Transfer
    val fullRange: Boolean
    private val stMatrix = FloatArray(16)
    private val info = MediaCodec.BufferInfo()
    /** The decoder MediaCodecList chose for this file, named in errors. */
    val codecName: String

    private var inputDone = false
    private var outputDone = false
    /** An output buffer already dequeued but not yet due: (index, presentation time). */
    private var held: Pair<Int, Long>? = null
    /** Presentation time of the frame now in [texture], or null if none since the last seek. */
    var shownPtsUs: Long? = null
        private set

    init {
        try {
            extractor.setDataSource(pfd.fileDescriptor)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: throw IOException("The file has no video track.")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            transfer = when (format.intOrNull(MediaFormat.KEY_COLOR_TRANSFER)) {
                MediaFormat.COLOR_TRANSFER_ST2084 -> Transfer.PQ
                MediaFormat.COLOR_TRANSFER_HLG -> Transfer.HLG
                else -> Transfer.SDR
            }
            fullRange = format.intOrNull(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
            // Rotation is applied by the compositor's placement, so the decoder must not apply it too.
            if (format.containsKey(MediaFormat.KEY_ROTATION)) format.setInteger(MediaFormat.KEY_ROTATION, 0)
            val name = DecoderChoice.videoDecoderFor(format)
                ?: throw IOException(CodecPreference.prefix() + "This device has no ${if (CodecPreference.hardware) "" else "software "}decoder for ${format.getString(MediaFormat.KEY_MIME)} at ${format.intOrNull(MediaFormat.KEY_WIDTH)}×${format.intOrNull(MediaFormat.KEY_HEIGHT)}.")
            val tex = IntArray(1)
            GLES30.glGenTextures(1, tex, 0)
            texture = tex[0]
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            surfaceTexture = SurfaceTexture(texture)
            surfaceTexture.setOnFrameAvailableListener({ synchronized(lock) { frameAvailable = true; lock.notifyAll() } }, callbacks)
            surface = Surface(surfaceTexture)
            codecName = name
            codec = MediaCodec.createByCodecName(name)
            codec.configure(format, surface, null, 0)
            codec.start()
        } catch (e: Exception) {
            extractor.release()
            pfd.close()
            throw if (e is IOException) e else IOException(e.message ?: e.javaClass.simpleName, e)
        }
    }

    /** The texture matrix for the frame now shown, after [rotationDegrees] of display rotation. */
    fun texMatrix(rotationDegrees: Int, pack: FloatArray = TexCoords.IDENTITY): FloatArray = TexCoords.video(rotationDegrees, stMatrix, pack)

    /**
     * Puts the frame for source time [sourceUs] into [texture]. Returns true if a frame is shown (it may
     * be the one already there). Throws [IOException] if the decoder fails or stops producing frames.
     */
    fun frameAt(sourceUs: Long): Boolean {
        val shown = shownPtsUs
        val next = held?.second
        // Already showing the right frame: the request lies between it and the next one (or the file ended).
        if (shown != null && sourceUs >= shown && ((next != null && sourceUs < next) || (next == null && outputDone))) return true
        // Going back, or far ahead, is faster from the previous sync frame than decoding forward.
        if (shown == null || sourceUs < shown || sourceUs - (next ?: shown) > FORWARD_DECODE_LIMIT_US) seek(sourceUs)

        var candidate: Pair<Int, Long>? = null
        val deadline = System.nanoTime() + STALL_LIMIT_NS
        while (true) {
            val h = held
            if (h != null) {
                if (h.second <= sourceUs) {
                    candidate?.let { codec.releaseOutputBuffer(it.first, false) }
                    candidate = h
                    held = null
                    continue
                }
                break // the next frame is later than the request: the candidate is the answer
            }
            if (outputDone) break
            pull(deadline)
        }
        // Right after a seek, a source whose first frame starts after the request shows that first frame.
        if (candidate == null && shownPtsUs == null) {
            candidate = held
            held = null
        }
        val c = candidate ?: return shownPtsUs != null
        render(c)
        return true
    }

    /** Feeds input and takes at most one decoded frame into [held]; throws when nothing comes out by [deadline]. */
    private fun pull(deadline: Long) {
        feedInput()
        val index = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
        if (index >= 0) {
            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size > 0 || !eos) held = index to info.presentationTimeUs else codec.releaseOutputBuffer(index, false)
            if (eos) outputDone = true
        } else if (System.nanoTime() > deadline) {
            throw IOException("The video decoder $codecName stopped producing frames.")
        }
    }

    /**
     * Reading every frame in order (proxy files, PRV-08): puts the next frame into [texture] and returns its
     * presentation time, or null after the last one. Don't mix with [frameAt].
     */
    fun nextFrame(): Long? {
        val deadline = System.nanoTime() + STALL_LIMIT_NS
        while (held == null && !outputDone) pull(deadline)
        val h = held ?: return null
        held = null
        render(h)
        return h.second
    }

    /** The SurfaceTexture matrix of the frame now in [texture]. */
    val surfaceMatrix: FloatArray get() = stMatrix

    private fun render(frame: Pair<Int, Long>) {
        synchronized(lock) { frameAvailable = false }
        codec.releaseOutputBuffer(frame.first, true)
        synchronized(lock) {
            val end = System.nanoTime() + FRAME_WAIT_NS
            while (!frameAvailable) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) throw IOException("A frame decoded by $codecName did not reach the renderer in time.")
                lock.wait(left)
            }
        }
        surfaceTexture.updateTexImage()
        surfaceTexture.getTransformMatrix(stMatrix)
        shownPtsUs = frame.second
    }

    private fun seek(sourceUs: Long) {
        held?.let { codec.releaseOutputBuffer(it.first, false) }
        held = null
        codec.flush()
        extractor.seekTo(sourceUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        inputDone = false
        outputDone = false
        shownPtsUs = null
    }

    private fun feedInput() {
        if (inputDone) return
        repeat(MAX_INPUTS_PER_STEP) {
            val index = codec.dequeueInputBuffer(0)
            if (index < 0) return
            val buffer = codec.getInputBuffer(index) ?: return
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) {
                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
                return
            }
            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
        runCatching { surface.release() }
        runCatching { surfaceTexture.release() }
        GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
        runCatching { pfd.close() }
    }

    private companion object {
        /** Further ahead than this, seeking to a sync frame is faster than decoding forward. */
        const val FORWARD_DECODE_LIMIT_US = 1_500_000L
        const val DEQUEUE_TIMEOUT_US = 5_000L
        const val STALL_LIMIT_NS = 3_000_000_000L
        const val FRAME_WAIT_NS = 1_000_000_000L
        const val MAX_INPUTS_PER_STEP = 4

        fun MediaFormat.intOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null
    }
}
