package com.vedit.core.data

import com.vedit.core.model.AspectRatio
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameRate
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.project.ManifestCodec
import com.vedit.core.project.ProjectManifest
import com.vedit.core.project.ProjectStore
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class ProjectIndexingTest {
    private fun media(id: String, at: Long) = MediaItem(
        id, "content://x/$id", "$id.jpg", MediaType.IMAGE, MediaMetadata(container = "JPEG", sizeBytes = 1),
        Fingerprint(1, null, "a", "b"), importedAtMs = at,
    )

    @Test fun entityReflectsManifestAndFirstImportedMediaIsThumbnail() {
        val m = ProjectManifest(
            id = "p1", name = "Film", createdAtMs = 1, modifiedAtMs = 2, lastOpenedAtMs = 3, folder = "F",
            settings = ProjectSettings.of(AspectRatio.PORTRAIT_9_16, 1080, FrameRate.FPS_29_97),
            media = listOf(media("late", 20), media("early", 10)),
        )
        val e = ProjectIndexing.toEntity(m)
        assertEquals(1080, e.width)
        assertEquals(1920, e.height)
        assertEquals(30000, e.fpsNumerator)
        assertEquals(1001, e.fpsDenominator)
        assertEquals(2, e.mediaCount)
        assertEquals("early", e.thumbnailMediaId)
        assertEquals(null, e.loadError)
    }

    @Test fun sortsAndRecents() {
        val root = Files.createTempDirectory("idx").toFile()
        var t = 100L
        var n = 0
        val store = ProjectStore(root, ManifestCodec(), clock = { t }, newId = { "id${n++}" })
        val a = store.create("beta", ProjectSettings.DEFAULT)
        t = 200
        val b = store.create("Alpha", ProjectSettings.DEFAULT)
        t = 300
        store.save(store.loadOrThrow(a.id).copy(lastOpenedAtMs = 300))
        val rows = store.listIds().map { ProjectIndexing.toEntity(store.loadOrThrow(it)) }
        assertEquals(listOf("Alpha", "beta"), ProjectIndexing.sort(rows, ProjectSort.NAME).map { it.name })
        assertEquals(listOf("beta", "Alpha"), ProjectIndexing.sort(rows, ProjectSort.MODIFIED).map { it.name })
        assertEquals(listOf("Alpha", "beta"), ProjectIndexing.sort(rows, ProjectSort.CREATED).map { it.name })
        assertEquals(listOf("beta"), ProjectIndexing.recent(rows).map { it.name })
        assertEquals(b.id, ProjectIndexing.sort(rows, ProjectSort.LAST_OPENED).last().id)
    }
}
