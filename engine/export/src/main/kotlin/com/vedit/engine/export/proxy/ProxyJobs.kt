package com.vedit.engine.export.proxy

import android.content.Context
import android.content.Intent
import com.vedit.core.model.MediaItem
import com.vedit.core.model.proxy.ProxyQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** One proxy to make: [item]'s video at [quality] into [output]. */
data class ProxyTask(val item: MediaItem, val quality: ProxyQuality, val output: File)

/** Where proxy making is (PRV-08), for the editor and the notification. */
data class ProxyState(
    /** The task being made, or null when idle. */
    val current: ProxyTask? = null,
    val fraction: Double = 0.0,
    /** Tasks waiting after [current]. */
    val queued: Int = 0,
    /** Why the job is waiting (heat, an export), or null while it works. */
    val waiting: String? = null,
    /** Proxies finished since the queue was last empty, by media fingerprint file name. */
    val finished: Int = 0,
    /** Failures with the reason, newest last; kept until [ProxyJobs.acknowledge]. */
    val failures: List<String> = emptyList(),
) {
    val busy: Boolean get() = current != null
}

/**
 * The proxy queue of the app (PRV-08): tasks are added here and made one at a time by [ProxyService], a foreground
 * service of type mediaProcessing with progress and Cancel. Tasks already queued or whose file exists are skipped.
 */
object ProxyJobs {
    private val _state = MutableStateFlow(ProxyState())
    val state: StateFlow<ProxyState> = _state.asStateFlow()
    private val queue = ArrayDeque<ProxyTask>()
    /** Bumped every time a proxy is finished, so the preview picks it up. */
    private val _done = MutableStateFlow(0)
    val done: StateFlow<Int> = _done.asStateFlow()

    /** Queues [tasks] and starts the service if needed; returns how many were added. */
    fun request(context: Context, tasks: List<ProxyTask>): Int {
        val added = synchronized(this) {
            val fresh = tasks.filter { t ->
                !t.output.isFile && queue.none { it.output == t.output } && _state.value.current?.output != t.output
            }.distinctBy { it.output }
            queue.addAll(fresh)
            if (fresh.isNotEmpty()) _state.value = _state.value.copy(queued = queue.size)
            fresh.size
        }
        if (added > 0) context.startForegroundService(Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_START))
        return added
    }

    /** Stops the proxy being made and empties the queue. */
    fun cancel(context: Context) {
        synchronized(this) { queue.clear() }
        if (_state.value.busy) context.startService(Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_CANCEL))
        else _state.value = _state.value.copy(queued = 0)
    }

    /** The failures were shown. */
    fun acknowledge() {
        _state.value = _state.value.copy(failures = emptyList())
    }

    internal fun next(): ProxyTask? = synchronized(this) {
        val t = queue.removeFirstOrNull()
        _state.value = _state.value.copy(current = t, fraction = 0.0, queued = queue.size, waiting = null)
        t
    }

    internal fun progress(fraction: Double, waiting: String?) {
        _state.value = _state.value.copy(fraction = fraction, waiting = waiting)
    }

    internal fun finished() {
        _state.value = _state.value.copy(finished = _state.value.finished + 1)
        _done.value = _done.value + 1
    }

    internal fun failed(reason: String) {
        _state.value = _state.value.copy(failures = (_state.value.failures + reason).takeLast(MAX_FAILURES))
    }

    internal fun hasQueued(): Boolean = synchronized(this) { queue.isNotEmpty() }

    /** The queue ran empty or was cancelled. */
    internal fun idle() = synchronized(this) {
        _state.value = _state.value.copy(current = null, fraction = 0.0, queued = 0, waiting = null, finished = 0)
    }

    private const val MAX_FAILURES = 5
}
