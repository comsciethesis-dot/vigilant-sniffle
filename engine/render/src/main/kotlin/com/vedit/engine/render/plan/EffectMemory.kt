package com.vedit.engine.render.plan

import android.app.ActivityManager
import android.content.Context

/**
 * How much graphics memory effect buffers may use (FX-01). On Android phones GPU buffers live in system RAM,
 * so the budget is a share of the physical RAM (ActivityManager.MemoryInfo.totalMem, never extended or virtual
 * RAM; CLAUDE.md "Device resources"): a sixteenth, at least [MIN_BYTES] and at most [MAX_BYTES]. On the
 * 12 GB GT 50 Pro that is 768 MB, about 23 buffers at 4K, while a 4K frame with three stacked effects needs
 * at most four.
 */
object EffectMemory {
    const val MIN_BYTES = 192L * 1024 * 1024
    const val MAX_BYTES = 768L * 1024 * 1024
    /** Used when the RAM can't be read. */
    const val FALLBACK_BYTES = MIN_BYTES

    fun budgetBytes(totalMemBytes: Long): Long = (totalMemBytes / 16).coerceIn(MIN_BYTES, MAX_BYTES)

    /** Bytes of one RGBA8 buffer. */
    fun bytes(width: Int, height: Int): Long = width.toLong() * height * 4

    fun measure(context: Context): Long {
        val am = context.getSystemService(ActivityManager::class.java) ?: return FALLBACK_BYTES
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return if (info.totalMem > 0) budgetBytes(info.totalMem) else FALLBACK_BYTES
    }
}
