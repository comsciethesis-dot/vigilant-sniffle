package com.vedit.engine.media.timeline

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.VLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

sealed interface AssetState<out T> {
    data object Loading : AssetState<Nothing>
    data class Ready<T>(val value: T) : AssetState<T>
    data class Failed(val reason: String) : AssetState<Nothing>
}

/**
 * Waveforms (MED-15) and thumbnail strips (TL-24) for the timeline. Each is made once in the background,
 * kept on disk in the app cache (keyed by the media fingerprint, so it survives relaunches and is shared
 * between projects), and held in memory while in use. Generation never runs on the caller's thread:
 * [request] returns immediately and [waveforms] / [filmstrips] update when results are ready.
 * Strips are dropped from memory on memory pressure and reloaded from disk when requested again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineAssetCache(context: Context, private val scope: CoroutineScope) {
    private val resolver = context.contentResolver
    private val waveDir = File(context.cacheDir, "timeline/waveforms-v1")
    private val filmDir = File(context.cacheDir, "timeline/filmstrips-v1")
    // One file at a time for each kind: decoding is heavy and must not starve the UI or the other kind.
    private val waveDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val filmDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val waveGenerator = WaveformGenerator(resolver)
    private val filmGenerator = FilmstripGenerator(resolver)

    private val _waveforms = MutableStateFlow<Map<String, AssetState<Waveform>>>(emptyMap())
    /** Keyed by [key]. */
    val waveforms: StateFlow<Map<String, AssetState<Waveform>>> = _waveforms.asStateFlow()
    private val _filmstrips = MutableStateFlow<Map<String, AssetState<Filmstrip>>>(emptyMap())
    /** Keyed by [key]. */
    val filmstrips: StateFlow<Map<String, AssetState<Filmstrip>>> = _filmstrips.asStateFlow()
    private val _evictions = MutableStateFlow(0)
    /** Increments whenever strips were dropped from memory, so screens can request what they show again. */
    val evictions: StateFlow<Int> = _evictions.asStateFlow()

    /** Bitmap budget for strips held in memory, from this process's measured heap limit. */
    private val filmBudgetBytes: Long = minOf(96L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 4)
    private val filmUse = LinkedHashMap<String, Int>(16, 0.75f, true)

    fun key(item: MediaItem): String = with(item.fingerprint) { "$sizeBytes-${headSha256.take(16)}-${tailSha256.take(16)}" }

    /** Starts making whatever [items] need and is not already in memory or in progress. */
    fun request(items: Collection<MediaItem>) {
        for (item in items) {
            if (item.hasUsableAudio) start(_waveforms, item) { loadWaveform(item, it) }
            if (item.type == MediaType.VIDEO) start(_filmstrips, item) { loadFilmstrip(item, it) }
        }
    }

    /** Forgets failures so the next [request] tries again, for example after media was relinked. */
    fun retryFailed() {
        _waveforms.update { m -> m.filterValues { it !is AssetState.Failed } }
        _filmstrips.update { m -> m.filterValues { it !is AssetState.Failed } }
    }

    /**
     * Called from `onTrimMemory`: once the app is in the background list, strips go first, because they
     * are cheap to reload from disk. Merely hiding the UI (for example the import picker) keeps them.
     */
    fun onTrimMemory(level: Int) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) return
        val dropped = synchronized(filmUse) { filmUse.keys.toSet().also { filmUse.clear() } }
        if (dropped.isEmpty()) return
        _filmstrips.update { m -> m - dropped }
        _evictions.update { it + 1 }
        VLog.i(TAG, "Dropped ${dropped.size} thumbnail strips from memory (trim level $level)")
    }

    private fun <T> start(flow: MutableStateFlow<Map<String, AssetState<T>>>, item: MediaItem, load: (String) -> T) {
        val key = key(item)
        var claimed: Boolean
        do {
            val current = flow.value
            if (key in current) {
                if (flow === _filmstrips) synchronized(filmUse) { filmUse[key] } // mark as recently used
                return
            }
            claimed = flow.compareAndSet(current, current + (key to AssetState.Loading))
        } while (!claimed)
        val dispatcher = if (flow === _waveforms) waveDispatcher else filmDispatcher
        scope.launch(dispatcher) {
            val state: AssetState<T> = try {
                AssetState.Ready(load(key))
            } catch (e: CancellationException) {
                flow.update { it - key }
                throw e
            } catch (e: IOException) {
                VLog.w(TAG, "Timeline asset failed for ${item.displayName}: ${e.message}")
                AssetState.Failed(e.message ?: "The file could not be read.")
            } catch (e: Exception) {
                VLog.e(TAG, "Timeline asset failed for ${item.displayName}", e)
                AssetState.Failed(e.message ?: e.javaClass.simpleName)
            }
            flow.update { it + (key to state) }
        }
    }

    private fun loadWaveform(item: MediaItem, key: String): Waveform {
        val file = File(waveDir, "$key.vwf")
        readCached(file) { Waveform.decode(it.inputStream()) }?.let { return it }
        val waveform = waveGenerator.generate(Uri.parse(item.uri))
        writeAtomically(file, waveform.encode())
        return waveform
    }

    private fun loadFilmstrip(item: MediaItem, key: String): Filmstrip {
        val file = File(filmDir, "$key.vfs")
        val bytes = readCached(file) { it.readBytes().also { b -> FilmstripLayout.decode(b.inputStream()) } }
            ?: filmGenerator.generate(Uri.parse(item.uri), item.metadata.durationUs ?: 1_000_000L,
                pictureRect = item.metadata.packedAlpha?.let { com.vedit.core.model.ai.PackedAlphaMath.uprightPictureRect(it, item.metadata.rotationDegrees) }).also { writeAtomically(file, it) }
        val (layout, jpeg) = FilmstripLayout.decode(bytes.inputStream())
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        val sprite = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
            ?: throw IOException("The cached thumbnail strip could not be decoded.").also { file.delete() }
        val strip = Filmstrip(layout, sprite)
        remember(key, strip.byteCount)
        return strip
    }

    private fun remember(key: String, bytes: Int) {
        val evicted = mutableListOf<String>()
        synchronized(filmUse) {
            filmUse[key] = bytes
            var total = filmUse.values.sumOf { it.toLong() }
            val it = filmUse.entries.iterator()
            while (total > filmBudgetBytes && it.hasNext()) {
                val e = it.next()
                if (e.key == key) continue
                total -= e.value
                evicted += e.key
                it.remove()
            }
        }
        if (evicted.isNotEmpty()) {
            _filmstrips.update { m -> m - evicted.toSet() }
            _evictions.update { it + 1 }
        }
    }

    /** A damaged cache file is deleted and made again rather than trusted. */
    private fun <T> readCached(file: File, read: (File) -> T): T? {
        if (!file.isFile) return null
        return try {
            read(file)
        } catch (e: IOException) {
            VLog.w(TAG, "Discarding damaged cache file ${file.name}: ${e.message}")
            file.delete()
            null
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        try {
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "${target.name}.tmp-${System.nanoTime()}")
            FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            // The result is still used from memory; it is only made again next time.
            VLog.w(TAG, "Could not cache ${target.name}: ${e.message}")
        }
    }

    private companion object {
        const val TAG = "TimelineAssets"
    }
}
