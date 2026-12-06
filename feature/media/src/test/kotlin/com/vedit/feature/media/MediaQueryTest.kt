package com.vedit.feature.media

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaQueryTest {
    private fun item(id: String, type: MediaType, name: String, at: Long, dur: Long? = null, size: Long = 1, fav: Boolean = false, bin: String? = null) =
        MediaItem(id, "content://$id", name, type, MediaMetadata(container = "MP4", durationUs = dur, sizeBytes = size),
            Fingerprint(size, dur, "h", "t"), at, fav, bin)

    private val items = listOf(
        item("v1", MediaType.VIDEO, "Beach.mp4", 3, dur = 10, size = 50, fav = true, bin = "b"),
        item("a1", MediaType.AUDIO, "song.mp3", 2, dur = 30, size = 5),
        item("i1", MediaType.IMAGE, "Photo.jpg", 1, size = 7, bin = "b"),
    )

    @Test fun filtersByTypeFavoritesMissingAndBin() {
        assertEquals(listOf("v1"), MediaQuery(MediaFilter.VIDEO).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("v1"), MediaQuery(MediaFilter.FAVORITES).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("a1"), MediaQuery(MediaFilter.MISSING).apply(items, setOf("a1")).map { it.id })
        assertEquals(listOf("v1", "i1"), MediaQuery(bin = BinSelection.Bin("b")).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("a1"), MediaQuery(bin = BinSelection.Unsorted).apply(items, emptySet()).map { it.id })
    }

    @Test fun searchAndSort() {
        assertEquals(listOf("v1"), MediaQuery(search = "BEACH").apply(items, emptySet()).map { it.id })
        assertEquals(listOf("v1", "a1", "i1"), MediaQuery(sort = MediaSort.IMPORTED).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("v1", "i1", "a1"), MediaQuery(sort = MediaSort.NAME).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("a1", "v1", "i1"), MediaQuery(sort = MediaSort.DURATION).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("v1", "i1", "a1"), MediaQuery(sort = MediaSort.SIZE).apply(items, emptySet()).map { it.id })
        assertEquals(listOf("v1", "a1", "i1"), MediaQuery(sort = MediaSort.TYPE).apply(items, emptySet()).map { it.id })
    }
}
