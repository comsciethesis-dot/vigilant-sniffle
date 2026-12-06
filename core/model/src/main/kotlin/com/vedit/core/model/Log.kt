package com.vedit.core.model

/**
 * Minimal logging facade usable from pure Kotlin modules. The app installs a sink that writes
 * to the local log file (never uploaded) and to logcat. Until then, logging is a no-op.
 */
object VLog {
    enum class Level { DEBUG, INFO, WARN, ERROR }

    fun interface Sink {
        fun log(level: Level, tag: String, message: String, error: Throwable?)
    }

    @Volatile
    private var sink: Sink = Sink { _, _, _, _ -> }

    fun install(sink: Sink) {
        this.sink = sink
    }

    fun d(tag: String, message: String) = sink.log(Level.DEBUG, tag, message, null)
    fun i(tag: String, message: String) = sink.log(Level.INFO, tag, message, null)
    fun w(tag: String, message: String, error: Throwable? = null) = sink.log(Level.WARN, tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) = sink.log(Level.ERROR, tag, message, error)
}
