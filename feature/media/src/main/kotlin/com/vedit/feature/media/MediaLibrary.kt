package com.vedit.feature.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.ProjectSession
import com.vedit.core.data.di.IoDispatcher
import com.vedit.core.model.FingerprintMismatch
import com.vedit.core.model.Formatting
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.ai.PackedAlphaMath
import com.vedit.core.model.MediaType
import com.vedit.core.model.VLog
import com.vedit.core.model.media.MediaCopies
import com.vedit.core.model.timeline.RelinkChange
import com.vedit.core.model.timeline.RelinkEdits
import com.vedit.engine.media.MediaProber
import com.vedit.engine.media.ProbeResult
import com.vedit.engine.media.ThumbnailGenerator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ImportFailure(val name: String, val reason: String)
data class ImportDuplicate(val name: String, val existingName: String)
data class ImportReport(
    val added: List<MediaItem>,
    val duplicates: List<ImportDuplicate>,
    val failures: List<ImportFailure>,
    /**
     * The usable item for each picked file, in the order picked: newly added, or the one already in the
     * project for a duplicate. Files that failed are left out. Used to place picks on the timeline.
     */
    val inOrder: List<MediaItem> = added,
)

sealed interface RelinkCheck {
    data class Match(val candidate: Uri, val probe: ProbeResult.Supported) : RelinkCheck
    data class Mismatch(val candidate: Uri, val probe: ProbeResult.Supported, val differences: List<String>) : RelinkCheck
    data class Unusable(val reason: String) : RelinkCheck
}

/**
 * Media operations on the open project (MED-01, 04, 05, 08, 09, 10, 11). Files are only ever read:
 * nothing here writes to, moves or deletes an imported file.
 */
@Singleton
class MediaLibrary(
    context: Context,
    private val repository: ProjectRepository,
    private val io: CoroutineDispatcher,
    /** Takes a lasting read grant for a picked URI. Replaceable only so tests can use plain file URIs. */
    private val persistReadAccess: (ContentResolver, Uri) -> Unit,
    /**
     * Inspects a picked file. The device's [MediaProber] in the app; replaceable only so JVM tests can
     * describe files that Robolectric's media framework can't read.
     */
    probe: ((Uri) -> ProbeResult)? = null,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        repository: ProjectRepository,
        @IoDispatcher io: CoroutineDispatcher,
    ) : this(context, repository, io, { resolver, uri -> resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) })

    private val resolver = context.contentResolver
    private val probeFile: (Uri) -> ProbeResult = probe ?: MediaProber(resolver)::probe
    private val thumbnails = ThumbnailGenerator(resolver)

    /** Imports [uris] into [session], skipping duplicates. [onProgress] gets (index, total, name). */
    suspend fun import(
        session: ProjectSession,
        uris: List<Uri>,
        binId: String?,
        onProgress: (Int, Int, String) -> Unit,
    ): ImportReport = withContext(io) {
        val added = mutableListOf<MediaItem>()
        val inOrder = mutableListOf<MediaItem>()
        val duplicates = mutableListOf<ImportDuplicate>()
        val failures = mutableListOf<ImportFailure>()
        uris.forEachIndexed { index, uri ->
            onProgress(index, uris.size, uri.lastPathSegment.orEmpty())
            val existing = session.manifest.value.media + added
            existing.firstOrNull { it.uri == uri.toString() }?.let {
                duplicates += ImportDuplicate(it.displayName, it.displayName)
                inOrder += it
                return@forEachIndexed
            }
            when (val probe = probeFile(uri)) {
                is ProbeResult.Unsupported -> failures += ImportFailure(probe.displayName, probe.reason)
                is ProbeResult.Supported -> {
                    val dup = existing.firstOrNull { it.fingerprint.matches(probe.fingerprint) }
                    if (dup != null) {
                        duplicates += ImportDuplicate(probe.displayName, dup.displayName)
                        inOrder += dup
                        return@forEachIndexed
                    }
                    try {
                        persistReadAccess(resolver, uri)
                    } catch (e: SecurityException) {
                        failures += ImportFailure(probe.displayName, "Android did not grant lasting access to this file, so the project could not reopen it later (${e.message}).")
                        return@forEachIndexed
                    }
                    val item = MediaItem(
                        id = UUID.randomUUID().toString(),
                        uri = uri.toString(),
                        displayName = probe.displayName,
                        type = probe.type,
                        metadata = probe.metadata,
                        fingerprint = probe.fingerprint,
                        importedAtMs = System.currentTimeMillis(),
                        binId = binId,
                    )
                    makeThumbnail(session.id, item)
                    added += item
                    inOrder += item
                    session.update { m -> m.copy(media = m.media + item) }
                    VLog.i(TAG, "Imported ${item.type} ${item.metadata.container} into ${session.id}")
                }
            }
        }
        onProgress(uris.size, uris.size, "")
        failures.forEach { VLog.w(TAG, "Import refused: ${it.name}: ${it.reason}") }
        ImportReport(added, duplicates, failures, inOrder)
    }

    /**
     * Adds a file the app made itself inside the project's folder (for example a background-removed photo, AI-05)
     * to [session]: probed like any import, with a thumbnail, but no URI grant is needed for the app's own file.
     */
    suspend fun addGenerated(session: ProjectSession, file: File, metadata: (MediaMetadata) -> MediaMetadata = { it }): Result<MediaItem> = withContext(io) {
        when (val probe = probeFile(Uri.fromFile(file))) {
            is ProbeResult.Unsupported -> Result.failure(IllegalStateException(probe.reason))
            is ProbeResult.Supported -> {
                // [metadata] adds what only the writer knows, such as a video cut-out's packing (AI-06).
                val item = MediaItem(
                    id = UUID.randomUUID().toString(), uri = Uri.fromFile(file).toString(), displayName = file.name, type = probe.type,
                    metadata = metadata(probe.metadata), fingerprint = probe.fingerprint, importedAtMs = System.currentTimeMillis(),
                )
                makeThumbnail(session.id, item)
                session.update { m -> m.copy(media = m.media + item) }
                VLog.i(TAG, "Added generated ${item.type} ${item.metadata.container} to ${session.id}")
                Result.success(item)
            }
        }
    }

    /**
     * Copies every readable picked file of [session] into the project's own `media/` folder (MED-16), one at a time:
     * free space is checked first; each copy is written to a `.part` file, synced, checked against the item's size and
     * renamed into place, and only then does the item point at it. The picked files are only read. Cancelling or a
     * failure deletes the unfinished copy; the items copied before it stay copied. Returns how many were copied.
     */
    suspend fun copyIntoProject(
        session: ProjectSession,
        missing: Set<String>,
        onProgress: (index: Int, total: Int, fraction: Double, name: String) -> Unit,
        cancelled: () -> Boolean,
    ): Result<Int> = withContext(io) {
        val items = MediaCopies.toCopy(session.manifest.value.media, missing)
        if (items.isEmpty()) return@withContext Result.success(0)
        val dir = repository.mediaDir(session.id).apply { mkdirs() }
        MediaCopies.storageProblem(items, dir.usableSpace)?.let { return@withContext Result.failure(IllegalStateException(it)) }
        var copied = 0
        for ((i, item) in items.withIndex()) {
            if (cancelled()) break
            val target = java.io.File(dir, MediaCopies.fileName(item))
            val part = java.io.File(dir, target.name + ".part")
            try {
                val input = resolver.openInputStream(Uri.parse(item.uri)) ?: throw java.io.IOException("the file could not be opened")
                var done = 0L
                input.use { inp ->
                    java.io.FileOutputStream(part).use { out ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            if (cancelled()) throw kotlin.coroutines.cancellation.CancellationException("Copy cancelled")
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(i, items.size, if (item.fingerprint.sizeBytes > 0) done.toDouble() / item.fingerprint.sizeBytes else 0.0, item.displayName)
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
                if (done != item.fingerprint.sizeBytes) throw java.io.IOException("it is ${Formatting.bytes(done)} now, but ${Formatting.bytes(item.fingerprint.sizeBytes)} when it was imported")
                if (!part.renameTo(target)) throw java.io.IOException("the copy could not be put in place")
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                part.delete()
                break
            } catch (e: Exception) {
                part.delete()
                VLog.w(TAG, "Copy of ${item.id} failed: ${e.message}")
                return@withContext Result.failure(IllegalStateException("\"${item.displayName}\" could not be copied: ${e.message ?: e.javaClass.simpleName}. $copied of ${items.size} were copied.", e))
            }
            val uri = Uri.fromFile(target).toString()
            session.update { m -> m.copy(media = m.media.map { if (it.id == item.id) it.copy(uri = uri) else it }) }
            copied++
            VLog.i(TAG, "Copied media ${item.id} into ${session.id} (${target.length()} bytes)")
        }
        Result.success(copied)
    }

    private val pending = java.util.concurrent.ConcurrentHashMap<String, ImportReport>()

    /** A report from creating project [projectId] from picked media, for the editor to show once it opens. */
    fun leaveReport(projectId: String, report: ImportReport) { pending[projectId] = report }

    /** The report left for [projectId], once; null if there is none. */
    fun takeReport(projectId: String): ImportReport? = pending.remove(projectId)

    /** Ids of media whose files cannot be opened now, with the reason (MED-09). */
    suspend fun findMissing(items: List<MediaItem>): Map<String, String> = withContext(io) {
        items.mapNotNull { item ->
            // The owner sees one plain sentence (MED-09); the raw error only goes to the log.
            val reason: String? = try {
                val pfd = resolver.openFileDescriptor(Uri.parse(item.uri), "r")
                if (pfd == null) OFFLINE_MESSAGE else { pfd.close(); null }
            } catch (e: Exception) {
                VLog.w(TAG, "Can't open ${item.displayName}: ${e.javaClass.simpleName}: ${e.message}")
                OFFLINE_MESSAGE
            }
            reason?.let { item.id to it }
        }.toMap()
    }

    /** Creates thumbnails that are missing on disk for available items. Returns how many were made. */
    suspend fun ensureThumbnails(projectId: String, items: List<MediaItem>, missing: Set<String>): Int = withContext(io) {
        items.filter { it.id !in missing && !repository.thumbnailFile(projectId, it.id).isFile }
            .count { makeThumbnail(projectId, it) }
    }

    /** Compares the file at [candidate] with [item]'s fingerprint (MED-10). */
    suspend fun checkRelink(item: MediaItem, candidate: Uri): RelinkCheck = withContext(io) {
        when (val probe = probeFile(candidate)) {
            is ProbeResult.Unsupported -> RelinkCheck.Unusable(probe.reason)
            is ProbeResult.Supported -> {
                // Clips are typed by their media (a video clip can't show a photo), so the kind must match.
                if (probe.type != item.type) {
                    return@withContext RelinkCheck.Unusable("It is ${typeName(probe.type)}, but the missing file was ${typeName(item.type)}. Pick ${typeName(item.type)}.")
                }
                val diffs = item.fingerprint.mismatches(probe.fingerprint).map { describe(it) }
                if (diffs.isEmpty()) RelinkCheck.Match(candidate, probe) else RelinkCheck.Mismatch(candidate, probe, diffs)
            }
        }
    }

    /**
     * Points [item] at [candidate]. With a mismatch, the new file's metadata and fingerprint are recorded.
     * If the new file is shorter, clips made from it are shortened (or removed) to fit inside it, as one
     * undoable timeline edit; the returned list names them, so the owner can be told.
     */
    suspend fun applyRelink(session: ProjectSession, item: MediaItem, candidate: Uri, probe: ProbeResult.Supported): Result<List<RelinkChange>> =
        withContext(io) {
            try {
                persistReadAccess(resolver, candidate)
            } catch (e: SecurityException) {
                return@withContext Result.failure(IllegalStateException("Android did not grant lasting access to the chosen file (${e.message})."))
            }
            val updated = item.copy(
                uri = candidate.toString(), type = probe.type, metadata = probe.metadata, fingerprint = probe.fingerprint,
            )
            session.update { m -> m.copy(media = m.media.map { if (it.id == item.id) updated else it }) }
            var changes = emptyList<RelinkChange>()
            if (probe.metadata.durationUs != item.metadata.durationUs) {
                val fm = session.frameMath
                session.edit { t -> RelinkEdits.conformToSource(t, fm, item.id, probe.metadata.durationUs).also { changes = it.changes }.result }
            }
            repository.thumbnailFile(session.id, item.id).delete()
            makeThumbnail(session.id, updated)
            VLog.i(TAG, "Relinked media ${item.id} in ${session.id}; ${changes.size} clip(s) changed to fit")
            Result.success(changes)
        }

    /**
     * Removes [item] from the project (MED-11). The file itself is untouched. Refused, with the reason,
     * while timeline clips still use the item, so no clip is left pointing at nothing.
     */
    suspend fun remove(session: ProjectSession, item: MediaItem): Result<Unit> = withContext(io) {
        val used = session.manifest.value.timeline.clipsUsing(item.id).size
        if (used > 0) {
            val clips = if (used == 1) "1 clip" else "$used clips"
            return@withContext Result.failure(IllegalStateException("\"${item.displayName}\" is used by $clips on the timeline. Delete those clips first, then remove it."))
        }
        session.update { m -> m.copy(media = m.media.filterNot { it.id == item.id }) }
        repository.thumbnailFile(session.id, item.id).delete()
        Result.success(Unit)
    }

    private fun makeThumbnail(projectId: String, item: MediaItem): Boolean =
        thumbnails.generate(Uri.parse(item.uri), item.type, item.metadata.durationUs, repository.thumbnailFile(projectId, item.id),
            pictureRect = item.metadata.packedAlpha?.let { PackedAlphaMath.uprightPictureRect(it, item.metadata.rotationDegrees) })

    private fun typeName(t: MediaType) = when (t) {
        MediaType.VIDEO -> "a video"
        MediaType.AUDIO -> "an audio file"
        MediaType.IMAGE -> "a photo"
    }

    private fun describe(m: FingerprintMismatch): String = when (m) {
        is FingerprintMismatch.Size -> "Size differs: expected ${Formatting.bytes(m.expected)}, this file is ${Formatting.bytes(m.actual)}."
        is FingerprintMismatch.Duration -> "Duration differs: expected ${m.expectedUs?.let(Formatting::durationUs) ?: "none"}, this file is ${m.actualUs?.let(Formatting::durationUs) ?: "none"}."
        FingerprintMismatch.Content -> "Content differs: the start or end of the file is not the same."
    }

    companion object {
        private const val TAG = "MediaLibrary"
        /** What the owner sees for a file that can no longer be opened (MED-09). */
        const val OFFLINE_MESSAGE = "This file was renamed, moved or deleted. Tap to relink."
    }
}
