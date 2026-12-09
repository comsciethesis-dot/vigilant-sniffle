package com.vedit.engine.audio.record

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTimestamp
import android.media.MediaRecorder
import com.vedit.core.model.VLog

/**
 * The phone's microphone through [AudioRecord] (AUD-07): 48 kHz mono 16-bit PCM, checked at runtime. Its
 * timestamps (CLOCK_MONOTONIC, the clock of System.nanoTime and of the speaker's timestamps) let the recorder take
 * out the input delay. Android tells it through a recording callback when another app silences it.
 */
class AndroidMic(context: Context, override val sampleRate: Int = 48_000) : MicInput {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var record: AudioRecord? = null
    @Volatile override var silenced: Boolean = false
        private set

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            val mine = record?.activeRecordingConfiguration ?: return
            if (mine.isClientSilenced && !silenced) VLog.w(TAG, "Recording silenced by the system (another app took the microphone)")
            silenced = mine.isClientSilenced
        }
    }

    // RECORD_AUDIO is checked by the editor before recording starts; a refusal here becomes a MicException.
    @SuppressLint("MissingPermission")
    override fun start() {
        val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) throw MicException("This phone's microphone can't record ${sampleRate / 1000} kHz 16-bit sound (error $min).")
        val r = try {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.MIC)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(min * 4, sampleRate * 2 / 2)) // at least half a second
                .build()
        } catch (e: SecurityException) {
            throw MicException("VEDIT isn't allowed to use the microphone. Allow it in the app's settings.")
        } catch (e: Exception) {
            throw MicException("The microphone could not be opened: ${e.message ?: e.javaClass.simpleName}")
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            throw MicException("The microphone could not be opened. Another app may be using it.")
        }
        if (r.sampleRate != sampleRate) {
            r.release()
            throw MicException("The microphone records at ${r.sampleRate} Hz, not $sampleRate Hz.")
        }
        record = r
        audioManager?.registerAudioRecordingCallback(callback, null)
        r.startRecording()
        if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            release()
            throw MicException("The microphone is busy: another app is recording.")
        }
        VLog.i(TAG, "Microphone started: $sampleRate Hz mono, buffer ${r.bufferSizeInFrames} frames")
    }

    override fun read(buf: ShortArray): Int = record?.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING) ?: AudioRecord.ERROR_INVALID_OPERATION

    override fun stamp(): MicStamp? {
        val r = record ?: return null
        val ts = AudioTimestamp()
        return if (r.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) MicStamp(ts.framePosition, ts.nanoTime) else null
    }

    override fun release() {
        val r = record ?: return
        record = null
        runCatching { audioManager?.unregisterAudioRecordingCallback(callback) }
        runCatching { r.stop() }
        r.release()
    }

    private companion object { const val TAG = "Mic" }
}
