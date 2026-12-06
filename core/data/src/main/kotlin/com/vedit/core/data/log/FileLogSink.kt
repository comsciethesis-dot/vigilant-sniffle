package com.vedit.core.data.log

import android.util.Log
import com.vedit.core.model.VLog
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local log file (INF-08): `files/logs/vedit.log`, rotated to `vedit.1.log` at [maxBytes].
 * Also forwards to logcat. Logs stay on the device unless the owner exports them.
 */
class FileLogSink(val dir: File, private val maxBytes: Long = 1_000_000) : VLog.Sink {
    private val file = File(dir, "vedit.log")
    private val previous = File(dir, "vedit.1.log")
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    init {
        dir.mkdirs()
    }

    @Synchronized
    override fun log(level: VLog.Level, tag: String, message: String, error: Throwable?) {
        when (level) {
            VLog.Level.DEBUG -> Log.d(tag, message, error)
            VLog.Level.INFO -> Log.i(tag, message, error)
            VLog.Level.WARN -> Log.w(tag, message, error)
            VLog.Level.ERROR -> Log.e(tag, message, error)
        }
        if (level == VLog.Level.DEBUG) return
        try {
            if (file.length() > maxBytes) {
                previous.delete()
                file.renameTo(previous)
            }
            FileWriter(file, true).use { w ->
                w.append(format.format(Date())).append(' ').append(level.name.first()).append('/').append(tag)
                    .append(": ").append(message).append('\n')
                if (error != null) {
                    val sw = StringWriter()
                    error.printStackTrace(PrintWriter(sw))
                    w.append(sw.toString())
                }
            }
        } catch (_: Exception) {
            // Logging must never crash the app.
        }
    }

    /** Both log files, oldest first, for export. */
    fun files(): List<File> = listOf(previous, file).filter { it.isFile }

    @Synchronized
    fun clear() {
        previous.delete()
        file.delete()
    }

    fun sizeBytes(): Long = files().sumOf { it.length() }
}
