package com.vedit.core.model.export

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How an export ended (EXP-11). */
@Serializable
enum class ExportOutcome(val label: String) { DONE("Saved"), FAILED("Failed"), CANCELLED("Cancelled") }

/**
 * One finished, failed or cancelled export (EXP-11). [uri] is where it was saved (a content URI), null unless
 * [outcome] is [ExportOutcome.DONE]. [summary] says what was made, for example "1080×1920 · 30 fps · H.264 · Whole
 * timeline". Times are wall-clock milliseconds since the epoch.
 */
@Serializable
data class ExportRecord(
    val id: String,
    val projectId: String,
    val projectName: String,
    val displayName: String,
    val summary: String,
    val outcome: ExportOutcome,
    val finishedAtMs: Long,
    val elapsedMs: Long,
    val bytes: Long = 0,
    val uri: String? = null,
    val inGallery: Boolean = false,
    val mimeType: String = "video/mp4",
    /** The reason, for a failed export. */
    val message: String? = null,
)

/** The export history: newest first, at most [MAX] records, stored as JSON with a version. Pure. */
@Serializable
data class ExportHistory(val version: Int = VERSION, val records: List<ExportRecord> = emptyList()) {
    /** [record] added at the top; the oldest dropped past [MAX]. */
    fun add(record: ExportRecord): ExportHistory =
        copy(records = (listOf(record) + records.filter { it.id != record.id }).take(MAX))

    fun remove(id: String): ExportHistory = copy(records = records.filter { it.id != id })

    fun forProject(projectId: String): List<ExportRecord> = records.filter { it.projectId == projectId }

    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        const val VERSION = 1
        const val MAX = 100
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Reads a stored history; a newer version or damaged text is refused with the reason. */
        fun decode(text: String): Result<ExportHistory> = runCatching {
            val h = JSON.decodeFromString(serializer(), text)
            check(h.version <= VERSION) { "The export history was written by a newer version of the app (version ${h.version})." }
            h
        }
    }
}
