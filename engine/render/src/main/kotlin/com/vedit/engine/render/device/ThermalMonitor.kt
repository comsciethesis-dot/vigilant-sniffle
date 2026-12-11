package com.vedit.engine.render.device

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.vedit.core.model.VLog
import com.vedit.core.model.perf.Heat
import com.vedit.core.model.perf.ThermalPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The phone's thermal state as PowerManager reports it, and what it means for the app ([ThermalPolicy]). */
data class ThermalReading(val status: Int, val headroom: Float?, val heat: Heat)

/**
 * Thermal monitoring (DEV-06): PowerManager's thermal status listener, plus the 10-second headroom forecast read
 * every [POLL_MS] while started (PowerManager answers NaN when it is asked more often than it allows; that reading
 * is then ignored). Values are read from the device, never assumed.
 */
class ThermalMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val power = appContext.getSystemService(PowerManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val _reading = MutableStateFlow(read(power.currentThermalStatus, null))
    val reading: StateFlow<ThermalReading> = _reading.asStateFlow()
    private var started = false

    private val listener = PowerManager.OnThermalStatusChangedListener { status -> publish(status, _reading.value.headroom) }
    private val poll = object : Runnable {
        override fun run() {
            val h = runCatching { power.getThermalHeadroom(FORECAST_S) }.getOrNull()?.takeUnless { it.isNaN() }
            publish(power.currentThermalStatus, h ?: _reading.value.headroom)
            if (started) main.postDelayed(this, POLL_MS)
        }
    }

    fun start() {
        if (started) return
        started = true
        // Where the system refuses the listener (it throws on some builds and in tests), the poll still reads the status.
        runCatching { power.addThermalStatusListener(appContext.mainExecutor, listener) }
            .onFailure { VLog.w(TAG, "No thermal status listener (${it.message}); reading the status every ${POLL_MS / 1000} s instead") }
        main.post(poll)
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { power.removeThermalStatusListener(listener) }
        main.removeCallbacks(poll)
    }

    private fun publish(status: Int, headroom: Float?) {
        val next = read(status, headroom)
        if (next.heat != _reading.value.heat) VLog.i(TAG, "Heat ${_reading.value.heat} → ${next.heat} (status $status, headroom $headroom)")
        _reading.value = next
    }

    private fun read(status: Int, headroom: Float?) = ThermalReading(status, headroom, ThermalPolicy.heat(status, headroom))

    private companion object {
        const val TAG = "ThermalMonitor"
        const val FORECAST_S = 10
        const val POLL_MS = 10_000L
    }
}
