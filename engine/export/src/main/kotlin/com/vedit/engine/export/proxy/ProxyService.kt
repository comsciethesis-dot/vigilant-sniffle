package com.vedit.engine.export.proxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.vedit.core.model.VLog
import com.vedit.engine.export.ExportFailure
import com.vedit.engine.export.ExportJobs
import com.vedit.engine.export.R
import kotlin.coroutines.cancellation.CancellationException

/**
 * Makes the queued proxy files (PRV-08) one after another, in a foreground service of type mediaProcessing with a
 * partial wake lock, a progress notification and Cancel. While an export runs, proxy making waits (they would share
 * the decoders and the encoder). A cancelled or failed proxy leaves no file behind; failures are reported with
 * their reason and the next proxy is made.
 */
class ProxyService : Service() {
    @Volatile private var cancelled = false
    private var worker: Thread? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastNotified = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> { cancelled = true; return START_NOT_STICKY }
            ACTION_START -> Unit
            else -> { if (worker == null) stopSelf(); return START_NOT_STICKY }
        }
        ensureChannel()
        startForeground(ONGOING_ID, notification("Preparing proxies…", null), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        if (worker == null) launch()
        return START_NOT_STICKY
    }

    private fun launch() {
        cancelled = false
        worker = Thread({ work() }, "VeditProxies").apply { start() }
    }

    /** Android's time limit for mediaProcessing services was reached: stop. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ProxyJobs.failed("Android stopped making proxies because background media processing reached its time limit. Open the project again to continue.")
        cancelled = true
    }

    private fun work() {
        val power = getSystemService(PowerManager::class.java)
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vedit:proxies").apply { setReferenceCounted(false); acquire(MAX_WAKE_MS) }
        try {
            while (!cancelled) {
                val task = ProxyJobs.next() ?: break
                notifyProgress(task, 0.0, null, force = true)
                try {
                    ProxyMaker(contentResolver, task.item, task.quality, task.output, { cancelled }, { power.currentThermalStatus },
                        { if (ExportJobs.busy) "Waiting for the export to finish." else null }) { f, waiting ->
                        ProxyJobs.progress(f, waiting)
                        notifyProgress(task, f, waiting)
                    }.run()
                    ProxyJobs.finished()
                } catch (e: CancellationException) {
                    break
                } catch (e: ExportFailure) {
                    VLog.w(TAG, e.message ?: "Proxy failed")
                    ProxyJobs.failed(e.message ?: "A proxy could not be made.")
                } catch (e: Throwable) {
                    VLog.e(TAG, "Proxy failed", e)
                    ProxyJobs.failed("No proxy for \"${task.item.displayName}\": ${e.message ?: e.javaClass.simpleName}")
                }
            }
        } finally {
            if (lock.isHeld) lock.release()
            main.post { done() }
        }
    }

    /** On the main thread, after the worker stopped: start again if tasks arrived meanwhile, else stop. */
    private fun done() {
        worker = null
        if (!cancelled && ProxyJobs.hasQueued()) { launch(); return }
        ProxyJobs.idle()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notifyProgress(task: ProxyTask, f: Double, waiting: String?, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotified < NOTIFY_EVERY_MS) return
        lastNotified = now
        val text = waiting ?: "\"${task.item.displayName}\" · ${(f * 100).toInt()}%"
        getSystemService(NotificationManager::class.java).notify(ONGOING_ID, notification(text, f))
    }

    private fun notification(text: String, f: Double?): Notification {
        val cancel = PendingIntent.getService(this, 2, Intent(this, ProxyService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        val queued = ProxyJobs.state.value.queued
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_export_notification)
            .setContentTitle("Making proxies for a smooth preview" + if (queued > 0) " ($queued more)" else "")
            .setContentText(text)
            .setProgress(100, ((f ?: 0.0) * 100).toInt(), f == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Cancel", cancel).build())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Proxies", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress of proxy files made for a smooth preview"
            })
        }
    }

    override fun onDestroy() {
        cancelled = true
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.vedit.proxy.START"
        const val ACTION_CANCEL = "com.vedit.proxy.CANCEL"
        private const val CHANNEL = "proxies"
        private const val ONGOING_ID = 4201
        private const val TAG = "ProxyService"
        private const val NOTIFY_EVERY_MS = 1_000L
        private const val MAX_WAKE_MS = 6L * 60 * 60 * 1000
    }
}
