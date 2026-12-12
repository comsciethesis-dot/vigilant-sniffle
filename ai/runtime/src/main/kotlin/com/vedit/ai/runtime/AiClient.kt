package com.vedit.ai.runtime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.vedit.core.model.VLog
import com.vedit.core.model.ai.AiEvent
import com.vedit.core.model.ai.AiJob
import com.vedit.core.model.ai.AiWire
import com.vedit.core.project.ai.ModelStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Where a job is, as the app sees it. */
data class AiJobState(
    val job: AiJob,
    val status: Status = Status.QUEUED,
    val fraction: Float? = null,
    val text: String = "Waiting…",
    /** The result or failure reason once the job has ended. */
    val message: String? = null,
    val modelId: String? = null,
    val resultPath: String? = null,
) {
    enum class Status { QUEUED, RUNNING, DONE, FAILED, CANCELLED }
    val ended: Boolean get() = status == Status.DONE || status == Status.FAILED || status == Status.CANCELLED
}

/**
 * The app's side of the AI engine (AI-02): sends jobs to [AiService] in the `:ai` process and follows them. While a
 * job is open the client stays bound; if the engine's process dies (a model ended it, or Android stopped it for
 * memory), every open job fails with that reason instead of waiting for ever. Models are read here from the same
 * folder ([models]); only the engine writes it.
 */
@Singleton
class AiClient @Inject constructor(@ApplicationContext private val context: Context) {
    val models = ModelStore(AiService.modelsDir(context))

    private val _jobs = MutableStateFlow<List<AiJobState>>(emptyList())
    /** Jobs since the app started, newest last (ended ones until [dismiss]). */
    val jobs: StateFlow<List<AiJobState>> = _jobs.asStateFlow()
    private val _ended = MutableSharedFlow<AiJobState>(extraBufferCapacity = 32)
    /** Every job as it ends. */
    val ended: SharedFlow<AiJobState> = _ended.asSharedFlow()

    private val main = Handler(Looper.getMainLooper())
    private val unsent = ArrayDeque<AiJob>()
    private var service: Messenger? = null
    private var bound = false
    private val replies = Messenger(Handler(Looper.getMainLooper()) { msg -> onReply(msg); true })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.let { Messenger(it) }
            flush()
        }
        override fun onServiceDisconnected(name: ComponentName?) = engineGone()
        override fun onBindingDied(name: ComponentName?) = engineGone()
        override fun onNullBinding(name: ComponentName?) = engineGone()
    }

    fun newId(): String = UUID.randomUUID().toString()

    /** Queues [job]; follow it in [jobs] or with [await]. Call on any thread. */
    fun submit(job: AiJob) { main.post {
        _jobs.value = _jobs.value.filterNot { it.job.id == job.id } + AiJobState(job)
        unsent.addLast(job)
        try {
            context.startForegroundService(Intent(context, AiService::class.java).setAction(AiService.ACTION_FOREGROUND))
        } catch (e: Exception) {
            // Not allowed from the background; the job still runs while the app is bound, without the notification.
            VLog.w(TAG, "Couldn't start the AI engine in the foreground: ${e.message}")
        }
        if (!bound) {
            bound = context.bindService(Intent(context, AiService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) fail(unsent.toList(), "The AI engine couldn't be started.")
        }
        flush()
    } }

    /** Asks the engine to stop job [id]; its partial output is removed. */
    fun cancel(id: String) { main.post {
        val waiting = unsent.firstOrNull { it.id == id }
        if (waiting != null) {
            unsent.remove(waiting)
            update(id) { it.copy(status = AiJobState.Status.CANCELLED, message = "Cancelled.") }
            return@post
        }
        send(Message.obtain(null, AiProtocol.MSG_CANCEL).apply { data = Bundle().apply { putString(AiProtocol.KEY_ID, id) } })
    } }

    /** Forgets an ended job. */
    fun dismiss(id: String) { main.post { _jobs.value = _jobs.value.filterNot { it.job.id == id && it.ended } } }

    /** Waits until job [id] has ended and returns how. */
    suspend fun await(id: String): AiJobState = jobs.mapNotNull { list -> list.firstOrNull { it.job.id == id }?.takeIf { it.ended } }.first()

    private fun flush() {
        val s = service ?: return
        while (unsent.isNotEmpty()) {
            val job = unsent.removeFirst()
            val msg = Message.obtain(null, AiProtocol.MSG_SUBMIT).apply {
                replyTo = replies
                data = Bundle().apply { putString(AiProtocol.KEY_JSON, AiWire.encode(job)) }
            }
            try {
                s.send(msg)
            } catch (e: RemoteException) {
                unsent.addFirst(job)
                engineGone()
                return
            }
        }
    }

    private fun send(msg: Message) {
        try { service?.send(msg) } catch (e: RemoteException) { engineGone() }
    }

    private fun onReply(msg: Message) {
        if (msg.what != AiProtocol.MSG_EVENT) return
        val event = try { AiWire.decodeEvent(msg.data?.getString(AiProtocol.KEY_JSON).orEmpty()) } catch (e: Exception) { VLog.e(TAG, "Unreadable event", e); return }
        update(event.jobId) { s ->
            when (event) {
                is AiEvent.Started -> s.copy(status = AiJobState.Status.RUNNING, text = s.job.label)
                is AiEvent.Progress -> s.copy(status = AiJobState.Status.RUNNING, fraction = event.fraction, text = event.text)
                is AiEvent.Finished -> s.copy(status = AiJobState.Status.DONE, fraction = 1f, message = event.message, modelId = event.modelId, resultPath = event.resultPath)
                is AiEvent.Failed -> s.copy(status = AiJobState.Status.FAILED, message = event.reason)
                is AiEvent.Cancelled -> s.copy(status = AiJobState.Status.CANCELLED, message = "Cancelled.")
            }
        }
        unbindWhenIdle()
    }

    private fun update(id: String, change: (AiJobState) -> AiJobState) {
        var endedNow: AiJobState? = null
        _jobs.value = _jobs.value.map { s ->
            if (s.job.id != id) s else change(s).also { if (it.ended && !s.ended) endedNow = it }
        }
        endedNow?.let { _ended.tryEmit(it) }
    }

    private fun fail(jobs: List<AiJob>, reason: String) {
        jobs.forEach { j -> update(j.id) { it.copy(status = AiJobState.Status.FAILED, message = reason) } }
        unsent.removeAll { j -> jobs.any { it.id == j.id } }
    }

    /** The engine's process ended: every job it had fails with the reason; jobs not sent yet start it again. */
    private fun engineGone() {
        service = null
        if (bound) { runCatching { context.unbindService(connection) }; bound = false }
        val open = _jobs.value.filter { !it.ended && unsent.none { u -> u.id == it.job.id } }
        open.forEach { s ->
            VLog.w(TAG, "AI engine stopped during ${s.job.label}")
            update(s.job.id) {
                it.copy(
                    status = AiJobState.Status.FAILED,
                    message = "The AI engine stopped unexpectedly during \"${s.job.label}\". If a model was loading, its files may not be the model they look like; the model's entry says so.",
                )
            }
        }
        if (unsent.isNotEmpty()) {
            bound = context.bindService(Intent(context, AiService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) fail(unsent.toList(), "The AI engine couldn't be started.")
        }
    }

    /** With nothing open, let the engine go after a while, so its process (and any loaded model) can be freed. */
    private fun unbindWhenIdle() {
        main.removeCallbacks(unbindIfIdle)
        main.postDelayed(unbindIfIdle, IDLE_UNBIND_MS)
    }

    private val unbindIfIdle = Runnable {
        if (bound && unsent.isEmpty() && _jobs.value.all { it.ended }) {
            runCatching { context.unbindService(connection) }
            bound = false
            service = null
        }
    }

    private companion object {
        const val TAG = "AiClient"
        const val IDLE_UNBIND_MS = 60_000L
    }
}
