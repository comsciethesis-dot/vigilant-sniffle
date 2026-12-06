package com.vedit.feature.media

import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType

enum class MediaFilter(val label: String) { ALL("All"), VIDEO("Video"), AUDIO("Audio"), IMAGE("Images"), FAVORITES("Favorites"), MISSING("Missing") }

enum class MediaSort(val label: String) { IMPORTED("Date imported"), NAME("Name"), DURATION("Duration"), SIZE("Size"), TYPE("Type") }

/** Bin selection: every item, only items in no bin, or one bin. */
sealed interface BinSelection {
    data object All : BinSelection
    data object Unsorted : BinSelection
    data class Bin(val id: String) : BinSelection
}

/** Filtering, search and sorting of the media grid (MED-06, MED-12, MED-13). Pure for unit tests. */
data class MediaQuery(
    val filter: MediaFilter = MediaFilter.ALL,
    val search: String = "",
    val sort: MediaSort = MediaSort.IMPORTED,
    val bin: BinSelection = BinSelection.All,
) {
    fun apply(items: List<MediaItem>, missing: Set<String>): List<MediaItem> {
        val term = search.trim().lowercase()
        return items.asSequence()
            .filter {
                when (filter) {
                    MediaFilter.ALL -> true
                    MediaFilter.VIDEO -> it.type == MediaType.VIDEO
                    MediaFilter.AUDIO -> it.type == MediaType.AUDIO
                    MediaFilter.IMAGE -> it.type == MediaType.IMAGE
                    MediaFilter.FAVORITES -> it.favorite
                    MediaFilter.MISSING -> it.id in missing
                }
            }
            .filter {
                when (val b = bin) {
                    BinSelection.All -> true
                    BinSelection.Unsorted -> it.binId == null
                    is BinSelection.Bin -> it.binId == b.id
                }
            }
            .filter { term.isEmpty() || it.displayName.lowercase().contains(term) || it.metadata.container.lowercase() == term }
            .sortedWith(
                when (sort) {
                    MediaSort.IMPORTED -> compareByDescending<MediaItem> { it.importedAtMs }
                    MediaSort.NAME -> compareBy { it.displayName.lowercase() }
                    MediaSort.DURATION -> compareByDescending { it.metadata.durationUs ?: -1L }
                    MediaSort.SIZE -> compareByDescending { it.metadata.sizeBytes }
                    MediaSort.TYPE -> compareBy<MediaItem> { it.type.ordinal }.thenBy { it.displayName.lowercase() }
                }.thenBy { it.id },
            )
            .toList()
    }
}
