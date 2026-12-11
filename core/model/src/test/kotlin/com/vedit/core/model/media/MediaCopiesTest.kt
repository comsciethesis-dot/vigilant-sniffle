package com.vedit.core.model.media

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCopiesTest {
    private fun item(id: String, name: String, uri: String = "content://picker/$id", size: Long = 1_000_000) =
        MediaItem(id, uri, name, MediaType.VIDEO, MediaMetadata("MP4", sizeBytes = size), Fingerprint(size, null, "a", "b"), 0)

    @Test fun onlyReadablePickedFilesAreCopied() {
        val media = listOf(
            item("a", "a.mp4"),
            item("b", "b.mp4"),
            item("c", "c.mp4", uri = "file:///data/projects/p/media/c.mp4"),
            item("r", "voice.wav", uri = "file:///data/projects/p/recordings/r.wav"),
        )
        assertEquals(listOf("a"), MediaCopies.toCopy(media, missing = setOf("b")).map { it.id })
    }

    @Test fun fileNamesKeepAPlainExtension() {
        assertEquals("id1.mp4", MediaCopies.fileName(item("id1", "Trip.MP4")))
        assertEquals("id2", MediaCopies.fileName(item("id2", "no extension")))
        assertEquals("id3", MediaCopies.fileName(item("id3", "odd.name with space")))
    }

    @Test fun freeSpaceRule() {
        val items = listOf(item("a", "a.mp4", size = 500_000_000), item("b", "b.mp4", size = 250_000_000))
        assertEquals(750_000_000L + MediaCopies.RESERVE_BYTES, MediaCopies.requiredBytes(items))
        assertNull(MediaCopies.storageProblem(items, 2_000_000_000))
        val p = MediaCopies.storageProblem(items, 800_000_000)!!
        assertTrue(p, p.startsWith("Not enough free space to copy the media"))
    }
}
