package com.vedit.engine.export

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * MediaMuxer for one MP4 with a video and an audio track (EXP-01), or only one of them (a proxy file has no
 * sound, PRV-08). The muxer can only start once every expected track is known, and each track's format arrives
 * with its encoder's first output, so samples that come before that are copied and written once it starts.
 */
internal class MuxerSink(file: File, private val hasVideo: Boolean = true, private val hasAudio: Boolean = true) : AutoCloseable {
    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var videoTrack = -1
    private var audioTrack = -1
    private var started = false
    private var stopped = false
    private val pending = ArrayList<Triple<Boolean, ByteBuffer, MediaCodec.BufferInfo>>()

    /** Presentation time of the last video and audio samples written, for the track-length check. */
    var lastVideoUs = -1L
        private set
    var lastAudioUs = -1L
        private set

    fun addVideo(format: MediaFormat) {
        check(videoTrack < 0) { "The video encoder changed its output format during the export." }
        videoTrack = muxer.addTrack(format)
        startIfReady()
    }

    fun addAudio(format: MediaFormat) {
        check(audioTrack < 0) { "The audio encoder changed its output format during the export." }
        audioTrack = muxer.addTrack(format)
        startIfReady()
    }

    fun write(video: Boolean, data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.size <= 0) return
        if (!started) {
            val copy = ByteBuffer.allocateDirect(info.size)
            data.position(info.offset).limit(info.offset + info.size)
            copy.put(data).flip()
            val i = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
            pending += Triple(video, copy, i)
            return
        }
        data.position(info.offset).limit(info.offset + info.size)
        muxer.writeSampleData(if (video) videoTrack else audioTrack, data, info)
        if (video) lastVideoUs = info.presentationTimeUs else lastAudioUs = info.presentationTimeUs
    }

    /**
     * Sets where a track ends: MediaMuxer takes an empty end-of-stream sample at [ptsUs] as the end of the
     * last sample, so the track lasts exactly to [ptsUs] instead of a guessed last-sample length.
     */
    fun endTrack(video: Boolean, ptsUs: Long) {
        if (!started) return
        val last = if (video) lastVideoUs else lastAudioUs
        if (ptsUs <= last) return
        val info = MediaCodec.BufferInfo().apply { set(0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
        try {
            muxer.writeSampleData(if (video) videoTrack else audioTrack, ByteBuffer.allocateDirect(1), info)
        } catch (e: Exception) {
            com.vedit.core.model.VLog.w("MuxerSink", "The muxer refused the end marker of the ${if (video) "video" else "audio"} track: ${e.message}")
        }
    }

    private fun startIfReady() {
        if (started || (hasVideo && videoTrack < 0) || (hasAudio && audioTrack < 0)) return
        muxer.start()
        started = true
        pending.forEach { (v, b, i) -> write(v, b, i) }
        pending.clear()
    }

    /** Finishes the file. Throws if the muxer never started or can't write the index. */
    fun finish() {
        check(started) { "The encoders produced no output." }
        muxer.stop()
        stopped = true
    }

    override fun close() {
        if (started && !stopped) runCatching { muxer.stop() }
        runCatching { muxer.release() }
    }
}
