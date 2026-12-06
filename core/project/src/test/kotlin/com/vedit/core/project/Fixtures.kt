package com.vedit.core.project

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaBin
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.AspectRatio
import java.io.File
import java.nio.file.Files

/** Deterministic clock and ids for tests. */
class TestEnv {
    val root: File = Files.createTempDirectory("vedit-test").toFile()
    var now = 1_700_000_000_000L
    private var nextId = 1
    val clock: () -> Long = { now }
    val ids: () -> String = { "p${nextId++}" }

    fun store(writer: AtomicFileWriter = AtomicFileWriter()) = ProjectStore(root, ManifestCodec(), writer, clock, ids)
    fun backups(store: ProjectStore) = BackupManager(store, AtomicFileWriter(), clock)
}

fun sampleMedia(n: Int): MediaItem = MediaItem(
    id = "m$n",
    uri = "content://com.android.providers.media.documents/document/video%3A$n",
    displayName = "clip$n.mp4",
    type = MediaType.VIDEO,
    metadata = MediaMetadata(
        container = "MP4", mimeType = "video/mp4", videoCodec = "video/avc", audioCodec = "audio/mp4a-latm",
        durationUs = 5_000_000L + n, width = 1920, height = 1080, frameRate = 30.0, rotationDegrees = 90,
        bitrate = 12_000_000, audioSampleRate = 48_000, audioChannels = 2, sizeBytes = 1_000_000L + n,
    ),
    fingerprint = Fingerprint(1_000_000L + n, 5_000_000L + n, "head$n", "tail$n"),
    importedAtMs = 1_700_000_000_000L + n,
    favorite = n % 2 == 0,
    binId = if (n == 1) "b1" else null,
)

val sampleSettings: ProjectSettings = ProjectSettings.of(AspectRatio.LANDSCAPE_16_9, 1080, FrameRate.FPS_29_97)

fun ProjectStore.addMedia(id: String, vararg items: MediaItem): ProjectManifest {
    val m = loadOrThrow(id)
    return save(m.copy(media = m.media + items, bins = listOf(MediaBin("b1", "B-roll"))))
}
