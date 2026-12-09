package com.vedit.engine.audio.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.vedit.core.model.VLog

/**
 * Keeps a voiceover recording going (AUD-07) as a foreground service of type microphone, so Android lets the
 * microphone keep recording if the screen turns off or the owner switches apps. The recording itself runs in
 * [VoiceoverRecorder]; the notification's Stop asks the editor to stop through [VoiceoverJobs].
 */
class VoiceoverService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> try {
                ensureChannel()
                startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } catch (e: Exception) {
                // Recording still works while the editor is on screen; say why it may stop in the background.
                VLog.w(TAG, "Could not run as a microphone service: ${e.message}", e)
                VoiceoverJobs.serviceProblem = "Android didn't let VEDIT keep the microphone in the background (${e.message ?: e.javaClass.simpleName}). Keep the editor open while recording."
                stopSelf()
            }
            ACTION_STOP -> VoiceoverJobs.requestStop()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(this, 2, Intent(this, VoiceoverService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Recording a voiceover")
            .setContentText("VEDIT Studio is using the microphone.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Voiceover", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a voiceover is being recorded"
            })
        }
    }

    companion object {
        const val ACTION_START = "com.vedit.voiceover.START"
        const val ACTION_STOP = "com.vedit.voiceover.STOP"
        private const val CHANNEL = "voiceover"
        private const val ID = 4201
        private const val TAG = "VoiceoverService"
    }
}

/** The link between the editor's recording and [VoiceoverService]. */
object VoiceoverJobs {
    /** Set by the editor while it records: the notification's Stop calls it. */
    @Volatile var onStopRequested: (() -> Unit)? = null
    /** Why the service could not run, if it couldn't; the editor shows it. */
    @Volatile var serviceProblem: String? = null

    fun start(context: Context) {
        serviceProblem = null
        context.startForegroundService(Intent(context, VoiceoverService::class.java).setAction(VoiceoverService.ACTION_START))
    }

    fun end(context: Context) {
        onStopRequested = null
        context.stopService(Intent(context, VoiceoverService::class.java))
    }

    internal fun requestStop() { onStopRequested?.invoke() }
}
