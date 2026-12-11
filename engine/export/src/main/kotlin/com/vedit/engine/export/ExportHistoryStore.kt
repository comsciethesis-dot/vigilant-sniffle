package com.vedit.engine.export

import android.content.Context
import com.vedit.core.model.VLog
import com.vedit.core.model.export.ExportHistory
import com.vedit.core.model.export.ExportRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream

/**
 * The export history (EXP-11), kept in app storage as `export-history.json` and written atomically (temp file,
 * sync, rename), like a project. A damaged or newer file is kept aside as `.unreadable` and the history starts
 * empty, so a bad file never stops exports. Only the list of exports is kept; the files belong to the owner.
 */
object ExportHistoryStore {
    private val _history = MutableStateFlow(ExportHistory())
    val history: StateFlow<ExportHistory> = _history.asStateFlow()
    @Volatile private var file: File? = null

    /** Loads the history once; cheap after the first call. */
    fun load(context: Context) {
        synchronized(this) {
            if (file != null) return
            val f = File(context.filesDir, FILE_NAME).also { file = it }
            if (!f.exists()) return
            ExportHistory.decode(f.readText())
                .onSuccess { _history.value = it }
                .onFailure { e ->
                    VLog.w(TAG, "The export history could not be read: ${e.message}; it was set aside")
                    f.renameTo(File(f.parentFile, "$FILE_NAME.unreadable"))
                }
        }
    }

    fun add(context: Context, record: ExportRecord) = update(context) { it.add(record) }

    fun remove(context: Context, id: String) = update(context) { it.remove(id) }

    private fun update(context: Context, change: (ExportHistory) -> ExportHistory) {
        load(context)
        synchronized(this) {
            val next = change(_history.value)
            _history.value = next
            runCatching { write(file!!, next.encode()) }.onFailure { VLog.w(TAG, "The export history could not be saved: ${it.message}") }
        }
    }

    private fun write(target: File, text: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(temp).use { out ->
            out.write(text.toByteArray())
            out.flush()
            out.fd.sync()
        }
        if (!temp.renameTo(target)) throw java.io.IOException("Could not replace ${target.name}")
    }

    private const val TAG = "ExportHistory"
    const val FILE_NAME = "export-history.json"
}
