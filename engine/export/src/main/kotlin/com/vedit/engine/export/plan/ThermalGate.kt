package com.vedit.engine.export.plan

/**
 * Export under heat (DEV-02 export side): at PowerManager's SEVERE status or above the export pauses,
 * and it resumes once the phone has cooled to MODERATE or below. Pure, with the PowerManager values
 * (NONE 0, LIGHT 1, MODERATE 2, SEVERE 3, CRITICAL 4, EMERGENCY 5, SHUTDOWN 6).
 */
object ThermalGate {
    const val SEVERE = 3
    const val MODERATE = 2

    /** Whether to stay or become paused, given the current [status] and whether it is [paused] now. */
    fun paused(status: Int, paused: Boolean): Boolean = if (paused) status > MODERATE else status >= SEVERE
}

/** Time left from the work done so far, not counting time spent paused for heat. */
object Eta {
    fun remainingMs(activeMs: Long, fraction: Double): Long? {
        if (fraction <= 0.02 || activeMs < 1_000) return null
        return (activeMs / fraction * (1 - fraction)).toLong()
    }
}
