package com.vedit.ai.runtime

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.os.RemoteException
import com.vedit.ai.vision.MediaPipeModels
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.project.ai.ModelImportException
import com.vedit.core.project.ai.ModelJobCancelled
import com.vedit.core.project.ai.ModelStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/** Message codes and keys between [AiClient] and [AiService]. */
internal object AiProtocol {
    const val MSG_SUBMIT = 1
    const val MSG_CANCEL = 2
    const val MSG_EVENT = 3
    const val KEY_JSON = "json"
    const val KEY_ID = "id"
}

/**
 * The AI engine (AI-02): a foreground service of type mediaProcessing in its own process (`:ai`). Jobs arrive from
 * [AiClient] as JSON over a Messenger and run one at a time on a worker thread with a partial wake lock, a progress
 * notification and Cancel; every job reports Started, Progress and Finished, Failed or Cancelled back to the client
 * that sent it. Models stay loaded between jobs ([ModelHost]) and are unloaded on memory pressure when idle, and
 * when the service ends.
 */
class AiService : Service() {
    private class Pending(val job: AiJob, val reply: Messenger?)

    private val main = Handler(Looper.getMainLooper())
    private val queue = LinkedBlockingDeque<Pending>()
    private val cancelled: MutableSet<String> = ConcurrentHashMap.newKeySet()
    @Volatile private var current: Pending? = null
    @Volatile private var worker: Thread? = null
    private var lastNotified = 0L
    private lateinit var store: ModelStore
    private lateinit var host: ModelHost
    private lateinit var jobs: ModelJobs

    private val messenger = Messenger(Handler(Looper.getMainLooper()) { msg -> onMessage(msg); true })

    override fun onCreate() {
        super.onCreate()
        store = ModelStore(modelsDir(this))
        store.root.mkdirs()
        // No job runs yet, so anything half-written belongs to a job that was interrupted.
        store.cleanLeftovers()
        val am = getSystemService(ActivityManager::class.java)
        host = ModelHost(store, { ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.let { MemoryNow(it.totalMem, it.availMem) } },
            loadVision = { m, dir -> MediaPipeModels.load(this, m, dir) })
        jobs = ModelJobs(contentResolver, store, host)
        VLog.i(TAG, "AI engine started")
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> current?.let { cancelled += it.job.id }
            ACTION_FOREGROUND -> {
                ensureChannel()
                startForeground(ONGOING_ID, notification("Starting…", null), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
                // The client sends its job right after this; if none arrives, the worker's idle wait ends the foreground state.
                ensureWorker()
            }
        }
        return START_NOT_STICKY
    }

    private fun onMessage(msg: Message) {
        val data = msg.data ?: return
        when (msg.what) {
            AiProtocol.MSG_SUBMIT -> {
                val job = try {
                    AiWire.decodeJob(data.getString(AiProtocol.KEY_JSON).orEmpty())
                } catch (e: Exception) {
                    VLog.e(TAG, "Unreadable job", e)
                    return
                }
                queue.add(Pending(job, msg.replyTo))
                ensureWorker()
            }
            AiProtocol.MSG_CANCEL -> {
                val id = data.getString(AiProtocol.KEY_ID) ?: return
                val waiting = queue.firstOrNull { it.job.id == id }
                if (waiting != null && queue.remove(waiting)) send(waiting.reply, AiEvent.Cancelled(id)) else cancelled += id
            }
        }
    }

    @Synchronized
    private fun ensureWorker() {
        if (worker?.isAlive == true) return
        worker = Thread({ work() }, "VeditAi").apply { start() }
    }

    private fun work() {
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vedit:ai").apply { setReferenceCounted(false) }
        try {
            while (true) {
                val p = queue.poll(IDLE_WAIT_S, TimeUnit.SECONDS) ?: break
                if (p.job.id in cancelled) { send(p.reply, AiEvent.Cancelled(p.job.id)); continue }
                lock.acquire(MAX_WAKE_MS)
                try { run(p) } finally { if (lock.isHeld) lock.release() }
            }
        } finally {
            main.post {
                worker = null
                if (queue.isNotEmpty()) ensureWorker() else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun run(p: Pending) {
        current = p
        val id = p.job.id
        send(p.reply, AiEvent.Started(id))
        notifyProgress(p.job.label, null, force = true)
        val ctx = object : JobContext {
            override val cancelled: Boolean get() = id in this@AiService.cancelled
            override fun progress(fraction: Float?, text: String) {
                send(p.reply, AiEvent.Progress(id, fraction, text), throttle = true)
                notifyProgress(text, fraction)
            }
        }
        val event = try {
            jobs.run(p.job, ctx)
        } catch (e: ModelJobCancelled) {
            AiEvent.Cancelled(id)
        } catch (e: ModelImportException) {
            AiEvent.Failed(id, e.message ?: "The import failed.")
        } catch (e: JobFailure) {
            AiEvent.Failed(id, e.message ?: "The job failed.")
        } catch (e: ModelLoadException) {
            AiEvent.Failed(id, e.message ?: "The model can't be loaded.")
        } catch (e: OutOfMemoryError) {
            host.unloadIfIdle()
            AiEvent.Failed(id, "The AI engine ran out of memory. Close other apps, or use a smaller model.")
        } catch (e: Throwable) {
            VLog.e(TAG, "Job ${p.job.label} failed", e)
            AiEvent.Failed(id, "${p.job.label} failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            current = null
            cancelled -= id
            lastProgressSent = 0L
        }
        send(p.reply, event)
    }

    @Volatile private var lastProgressSent = 0L

    private fun send(reply: Messenger?, event: AiEvent, throttle: Boolean = false) {
        if (reply == null) return
        if (throttle) {
            val now = System.currentTimeMillis()
            if (now - lastProgressSent < PROGRESS_EVERY_MS) return
            lastProgressSent = now
        }
        try {
            reply.send(Message.obtain(null, AiProtocol.MSG_EVENT).apply { data = Bundle().apply { putString(AiProtocol.KEY_JSON, AiWire.encode(event)) } })
        } catch (e: RemoteException) {
            // The app's process is gone; the job's result stays on disk (models) and the next client asks again.
            VLog.w(TAG, "The app didn't receive ${event.javaClass.simpleName} for ${event.jobId}")
        }
    }

    private fun notifyProgress(text: String, f: Float?, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotified < NOTIFY_EVERY_MS) return
        lastNotified = now
        getSystemService(NotificationManager::class.java).notify(ONGOING_ID, notification(text, f))
    }

    private fun notification(text: String, f: Float?): Notification {
        val cancel = PendingIntent.getService(this, 3, Intent(this, AiService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        val waiting = queue.size
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_ai_notification)
            .setContentTitle("AI" + if (waiting > 0) " ($waiting more waiting)" else "")
            .setContentText(text)
            .setProgress(100, ((f ?: 0f) * 100).toInt(), f == null)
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
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "AI", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress of model imports and AI jobs"
            })
        }
    }

    /** Android's daily time limit for mediaProcessing services was reached: stop the job that runs. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        current?.let { cancelled += it.job.id }
        VLog.w(TAG, "Foreground time limit reached")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && host.unloadIfIdle()) VLog.i(TAG, "Memory pressure ($level): models unloaded")
    }

    override fun onDestroy() {
        current?.let { cancelled += it.job.id }
        host.unloadIfIdle()
        VLog.i(TAG, "AI engine stopped")
        super.onDestroy()
    }

    companion object {
        const val ACTION_FOREGROUND = "com.vedit.ai.FOREGROUND"
        const val ACTION_CANCEL = "com.vedit.ai.CANCEL"
        private const val CHANNEL = "ai"
        private const val ONGOING_ID = 4301
        private const val TAG = "AiService"
        private const val NOTIFY_EVERY_MS = 1_000L
        private const val PROGRESS_EVERY_MS = 200L
        private const val IDLE_WAIT_S = 20L
        private const val MAX_WAKE_MS = 2L * 60 * 60 * 1000

        /** Where imported models live; the same folder for the app and the AI engine. */
        fun modelsDir(context: android.content.Context): File = File(context.filesDir, "models")
    }
}
