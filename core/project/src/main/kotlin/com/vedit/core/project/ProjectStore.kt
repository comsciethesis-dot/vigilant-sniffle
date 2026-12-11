package com.vedit.core.project

import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.VLog
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Result of loading a project from disk. */
sealed interface LoadResult {
    /** [recoveredFromBackup] names the backup used when `project.json` was damaged. */
    data class Loaded(val manifest: ProjectManifest, val recoveredFromBackup: String? = null) : LoadResult
    data class Failed(val id: String, val message: String, val error: ManifestException? = null) : LoadResult
}

/**
 * On-disk project storage. Layout under [root]:
 * ```
 * projects/<id>/project.json   manifest (source of truth)
 * projects/<id>/thumbs/        media thumbnails (regenerable)
 * projects/<id>/backups/       rolling manifest backups
 * ```
 * New project directories are assembled in a hidden staging directory and renamed into place,
 * so a crash never leaves a half-created project. Deletion renames first, then deletes.
 * Imported media files are never touched: projects only hold references to them.
 */
class ProjectStore(
    val root: File,
    val codec: ManifestCodec = ManifestCodec(),
    private val writer: AtomicFileWriter = AtomicFileWriter(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    val projectsDir: File = File(root, "projects")

    init {
        projectsDir.mkdirs()
        cleanupLeftovers()
    }

    fun projectDir(id: String): File {
        require(ID_PATTERN.matches(id)) { "Invalid project id: $id" }
        return File(projectsDir, id)
    }

    fun manifestFile(id: String): File = File(projectDir(id), MANIFEST)
    fun thumbsDir(id: String): File = File(projectDir(id), THUMBS)
    fun backupsDir(id: String): File = File(projectDir(id), BACKUPS)
    /** Voiceovers recorded in the app (AUD-07): project files, copied with the project and kept in `.vedit` files. */
    fun recordingsDir(id: String): File = File(projectDir(id), RECORDINGS)
    /** Media copied into the project (MED-16): project files, copied with the project but never put in `.vedit` files. */
    fun mediaDir(id: String): File = File(projectDir(id), MEDIA)

    fun exists(id: String): Boolean = manifestFile(id).isFile || backupsDir(id).isDirectory

    /** Ids of every project directory. */
    fun listIds(): List<String> = projectsDir.listFiles()
        ?.filter { it.isDirectory && !it.name.startsWith(".") && ID_PATTERN.matches(it.name) }
        ?.map { it.name }
        ?.sorted()
        .orEmpty()

    fun create(name: String, settings: ProjectSettings, folder: String? = null): ProjectManifest {
        val now = clock()
        val manifest = ProjectManifest(
            id = newId(), name = cleanName(name), createdAtMs = now, modifiedAtMs = now,
            folder = folder?.trim()?.takeIf { it.isNotEmpty() }, settings = settings,
        )
        installNew(manifest.id, codec.encodeBytes(manifest)) {}
        VLog.i(TAG, "Created project ${manifest.id}")
        return manifest
    }

    /** Saves [manifest] atomically, stamping the modification time. Returns what was written. */
    fun save(manifest: ProjectManifest): ProjectManifest {
        val stamped = manifest.copy(modifiedAtMs = maxOf(clock(), manifest.modifiedAtMs))
        writeManifestBytes(stamped.id, codec.encodeBytes(stamped))
        return stamped
    }

    /** Atomically replaces `project.json` with exactly [bytes]. The caller must have validated them. */
    fun writeManifestBytes(id: String, bytes: ByteArray) {
        val dir = projectDir(id)
        if (!dir.isDirectory) throw IOException("Project $id does not exist")
        writer.write(File(dir, MANIFEST), bytes)
    }

    fun readManifestBytes(id: String): ByteArray = manifestFile(id).readBytes()

    /**
     * Loads a project. If `project.json` is damaged or missing, the newest valid backup is restored
     * in its place (the damaged file is kept beside it as `project.json.damaged-<time>`).
     * A manifest from a newer app version is refused and left untouched.
     */
    fun load(id: String): LoadResult {
        val dir = projectDir(id)
        if (!dir.isDirectory) return LoadResult.Failed(id, "The project folder no longer exists.")
        AtomicFileWriter.cleanTempFiles(dir)
        val file = File(dir, MANIFEST)
        val primaryError: ManifestException = try {
            if (!file.isFile) throw ManifestException.Corrupt("project.json is missing")
            return LoadResult.Loaded(checkId(codec.decode(file.readBytes()), id))
        } catch (e: ManifestException.NewerVersion) {
            return LoadResult.Failed(id, e.message!!, e)
        } catch (e: ManifestException) {
            e
        } catch (e: IOException) {
            ManifestException.Corrupt("project.json could not be read (${e.message})", e)
        }
        VLog.w(TAG, "Project $id manifest unreadable: ${primaryError.message}")
        for (backup in backupFilesNewestFirst(id)) {
            val bytes = try { backup.readBytes() } catch (_: IOException) { continue }
            val manifest = try { checkId(codec.decode(bytes), id) } catch (_: ManifestException) { continue }
            if (file.exists()) {
                file.renameTo(File(dir, "$MANIFEST$DAMAGED_MARKER${clock()}"))
            }
            writer.write(file, bytes)
            VLog.w(TAG, "Project $id recovered from backup ${backup.name}")
            return LoadResult.Loaded(manifest, recoveredFromBackup = backup.name)
        }
        return LoadResult.Failed(id, "${primaryError.message} No valid backup was found.", primaryError)
    }

    fun loadOrThrow(id: String): ProjectManifest = when (val r = load(id)) {
        is LoadResult.Loaded -> r.manifest
        is LoadResult.Failed -> throw IOException(r.message, r.error)
    }

    fun rename(id: String, newName: String): ProjectManifest =
        save(loadOrThrow(id).copy(name = cleanName(newName)))

    fun setFolder(id: String, folder: String?): ProjectManifest =
        save(loadOrThrow(id).copy(folder = folder?.trim()?.takeIf { it.isNotEmpty() }))

    /** Copies the manifest, thumbnails, recordings and copied media (not backups) into a new project with a new id. */
    fun duplicate(id: String, newName: String): ProjectManifest {
        val source = loadOrThrow(id)
        val now = clock()
        val newProjectId = newId()
        val copy = Recordings.relocate(source.copy(
            id = newProjectId, name = cleanName(newName), createdAtMs = now, modifiedAtMs = now, lastOpenedAtMs = null,
        ), recordingsDir(newProjectId)).let { Recordings.relocateCopies(it, mediaDir(newProjectId)) { _ -> true } }
        installNew(copy.id, codec.encodeBytes(copy)) { staging ->
            thumbsDir(id).takeIf { it.isDirectory }?.copyRecursively(File(staging, THUMBS), overwrite = true)
            recordingsDir(id).takeIf { it.isDirectory }?.copyRecursively(File(staging, RECORDINGS), overwrite = true)
            mediaDir(id).takeIf { it.isDirectory }?.copyRecursively(File(staging, MEDIA), overwrite = true)
        }
        VLog.i(TAG, "Duplicated project $id as ${copy.id}")
        return copy
    }

    /** Deletes the project's own files. Media files the project refers to are never touched. */
    fun delete(id: String) {
        val dir = projectDir(id)
        if (!dir.exists()) return
        val trash = File(projectsDir, ".trash-$id-${clock()}")
        Files.move(dir.toPath(), trash.toPath(), StandardCopyOption.ATOMIC_MOVE)
        AtomicFileWriter.syncDirectory(projectsDir)
        trash.deleteRecursively()
        VLog.i(TAG, "Deleted project $id")
    }

    /**
     * Creates project [id] atomically: [populate] fills a staging directory that already contains
     * `project.json` with [manifestBytes]; the directory is then renamed into place.
     */
    fun installNew(id: String, manifestBytes: ByteArray, populate: (staging: File) -> Unit) {
        val target = projectDir(id)
        if (target.exists()) throw IOException("A project with id $id already exists")
        val staging = File(projectsDir, ".staging-$id")
        staging.deleteRecursively()
        try {
            staging.mkdirs()
            writer.write(File(staging, MANIFEST), manifestBytes)
            populate(staging)
            Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            AtomicFileWriter.syncDirectory(projectsDir)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun newProjectId(): String = newId()

    fun backupFilesNewestFirst(id: String): List<File> = backupsDir(id).listFiles()
        ?.filter { it.isFile && it.name.endsWith(".json") && !AtomicFileWriter.isTempFile(it) }
        ?.sortedByDescending { it.name }
        .orEmpty()

    fun sizeBytes(id: String): Long = projectDir(id).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Removes staging and trash directories left by an interrupted create, import or delete. */
    fun cleanupLeftovers() {
        projectsDir.listFiles()
            ?.filter { it.name.startsWith(".staging-") || it.name.startsWith(".trash-") }
            ?.forEach { it.deleteRecursively() }
    }

    private fun checkId(manifest: ProjectManifest, id: String): ProjectManifest {
        if (manifest.id != id) throw ManifestException.Corrupt("its id ${manifest.id} does not match the folder $id")
        return manifest
    }

    companion object {
        const val MANIFEST = "project.json"
        const val THUMBS = "thumbs"
        const val BACKUPS = "backups"
        const val RECORDINGS = "recordings"
        const val MEDIA = "media"
        const val DAMAGED_MARKER = ".damaged-"
        const val MAX_NAME_LENGTH = 100
        private const val TAG = "ProjectStore"
        private val ID_PATTERN = Regex("[A-Za-z0-9-]{1,64}")

        fun cleanName(name: String): String {
            val trimmed = name.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)
            return trimmed.ifEmpty { "Untitled project" }
        }
    }
}
