package com.vedit.engine.export

import com.vedit.engine.render.text.TextRenderer
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.vedit.core.model.VLog
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs the export (EXP-04) as a foreground service of type mediaProcessing, with a partial wake lock
 * so it keeps going with the screen off. The notification shows progress, the time left and Cancel.
 * A cancelled or failed export deletes its temp file and the destination document, and never touches
 * the project.
 */
class ExportService : Service() {
    @Volatile private var cancelled = false
    @Volatile private var timeoutReason: String? = null
    private var worker: Thread? = null
    private var lastNotified = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> { cancelled = true; return START_NOT_STICKY }
            ACTION_START -> Unit
            else -> { stopSelf(); return START_NOT_STICKY }
        }
        ensureChannel()
        val request = ExportJobs.take()
        startForeground(ONGOING_ID, progress(request?.displayName ?: "Export", null), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        if (request == null || worker != null) {
            if (worker == null) stopSelf()
            return START_NOT_STICKY
        }
        cancelled = false
        worker = Thread({ runExport(request) }, "VeditExport").apply { start() }
        return START_NOT_STICKY
    }

    /** Android's time limit for mediaProcessing services was reached: stop with that reason. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        timeoutReason = "Android stopped the export because background media processing reached its time limit. Try again with the app open."
        cancelled = true
    }

    private fun runExport(request: ExportRequest) {
        val job = request.job
        val temp = File(File(noBackupFilesDir, TEMP_DIR).apply { mkdirs(); listFiles()?.forEach { it.delete() } }, "export-${System.currentTimeMillis()}.mp4")
        val power = getSystemService(PowerManager::class.java)
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vedit:export").apply { setReferenceCounted(false); acquire(MAX_WAKE_MS) }
        val started = System.currentTimeMillis()
        val state = { phase: ExportState.Phase, p: ExportProgress -> ExportState.Running(job.projectId, request.displayName, phase, p) }
        try {
            val exporter = Exporter(contentResolver, TextRenderer.get(this), job, temp, { cancelled }, { power.currentThermalStatus }) { p ->
                ExportJobs.update(state(if (p.measuring) ExportState.Phase.MEASURING else ExportState.Phase.ENCODING, p))
                notifyProgress(request.displayName, p)
            }
            exporter.run()
            ExportJobs.update(state(ExportState.Phase.SAVING, ExportProgress(1.0, null, false)))
            notifyProgress(request.displayName, null, saving = true)
            val (uri, bytes) = when (val d = request.destination) {
                is ExportDestination.Document -> d.uri to DestinationCopy.copy(contentResolver, temp, d.uri) { cancelled }
                is ExportDestination.Gallery -> GallerySave.save(contentResolver, temp, d.fileName) { cancelled }
            }
            val elapsed = System.currentTimeMillis() - started
            VLog.i(TAG, "Export saved: $bytes bytes in $elapsed ms")
            ExportJobs.update(ExportState.Done(job.projectId, uri, request.displayName, bytes, elapsed, request.destination is ExportDestination.Gallery, exporter.measuredLufs))
            finished("Export finished", "Saved \"${request.displayName}\".")
        } catch (e: CancellationException) {
            temp.delete()
            discardDestination(request.destination)
            val reason = timeoutReason
            if (reason != null) {
                ExportJobs.update(ExportState.Failed(job.projectId, reason))
                finished("Export stopped", reason)
            } else {
                ExportJobs.update(ExportState.Cancelled(job.projectId))
                getSystemService(NotificationManager::class.java).cancel(DONE_ID)
            }
        } catch (e: Throwable) {
            temp.delete()
            discardDestination(request.destination)
            val message = (e as? ExportFailure)?.message ?: "The export failed: ${e.message ?: e.javaClass.simpleName}"
            VLog.e(TAG, message, e)
            ExportJobs.update(ExportState.Failed(job.projectId, message))
            finished("Export failed", message)
        } finally {
            if (lock.isHeld) lock.release()
            worker = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** A picked document is deleted again; a gallery entry is only created while saving and removes itself. */
    private fun discardDestination(d: ExportDestination) {
        if (d is ExportDestination.Document) DestinationCopy.deleteDocument(contentResolver, d.uri)
    }

    private fun notifyProgress(name: String, p: ExportProgress?, saving: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!saving && now - lastNotified < NOTIFY_EVERY_MS) return
        lastNotified = now
        getSystemService(NotificationManager::class.java).notify(ONGOING_ID, progress(name, p, saving))
    }

    private fun progress(name: String, p: ExportProgress?, saving: Boolean = false): Notification {
        val percent = ((p?.fraction ?: 0.0) * 100).toInt()
        val text = when {
            saving -> "Saving the video…"
            p == null -> "Starting…"
            p.thermalPaused -> "Paused: the phone is too hot. It continues once it cools down."
            p.measuring -> "Measuring loudness… $percent%"
            p.slowed -> "$percent% · running slower: the phone is warm"
            else -> "$percent%" + (p.remainingMs?.let { " · about ${formatRemaining(it)} left" } ?: "")
        }
        val cancel = PendingIntent.getService(this, 1, Intent(this, ExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_export_notification)
            .setContentTitle("Exporting \"$name\"")
            .setContentText(text)
            .setProgress(100, percent, p == null && !saving)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .addAction(Notification.Action.Builder(null, "Cancel", cancel).build())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun finished(title: String, text: String) {
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_export_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(DONE_ID, n)
    }

    private fun openApp(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Exports", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress of video exports"
            })
        }
    }

    override fun onDestroy() {
        cancelled = true
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.vedit.export.START"
        const val ACTION_CANCEL = "com.vedit.export.CANCEL"
        private const val CHANNEL = "exports"
        private const val ONGOING_ID = 4101
        private const val DONE_ID = 4102
        private const val TAG = "ExportService"
        private const val TEMP_DIR = "export-temp"
        private const val NOTIFY_EVERY_MS = 1_000L
        private const val MAX_WAKE_MS = 6L * 60 * 60 * 1000

        fun formatRemaining(ms: Long): String {
            val s = (ms + 999) / 1000
            return if (s < 60) "${s}s" else if (s < 3600) "${s / 60} min ${s % 60}s" else "${s / 3600} h ${(s / 60) % 60} min"
        }

        /** Free space where the temp file is written (DEV-03). */
        fun freeBytes(context: Context): Long = context.noBackupFilesDir.usableSpace
    }
}
