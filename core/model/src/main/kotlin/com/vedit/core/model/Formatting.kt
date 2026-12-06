package com.vedit.core.model

/** Display helpers shared by UI and reports. */
object Formatting {
    /** "1:02:03" or "2:03.4" style duration from microseconds, truncated to tenths of a second. */
    fun durationUs(us: Long): String {
        val totalTenths = us / 100_000
        val tenths = totalTenths % 10
        val totalSeconds = totalTenths / 10
        val s = totalSeconds % 60
        val m = (totalSeconds / 60) % 60
        val h = totalSeconds / 3600
        val ss = s.toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss.$tenths"
    }

    fun bytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
    }
}
