package com.vedit.engine.media.timeline

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Where the tiles of a video's thumbnail strip (TL-24) come from and how they are packed. Tile `i`
 * shows the source at `i × intervalUs` and stands for the source range up to the next tile. Tiles are
 * packed row by row into one sprite image, [columns] per row. Pure arithmetic, unit-tested.
 */
data class FilmstripLayout(
    val intervalUs: Long,
    val count: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val columns: Int = DEFAULT_COLUMNS,
) {
    init {
        require(intervalUs > 0 && count > 0 && tileWidth > 0 && tileHeight > 0 && columns > 0) { "invalid filmstrip layout $this" }
    }

    val rows: Int get() = (count + columns - 1) / columns
    val spriteWidth: Int get() = minOf(count, columns) * tileWidth
    val spriteHeight: Int get() = rows * tileHeight

    fun sampleTimeUs(tile: Int): Long = tile * intervalUs

    /** The tile that shows source time [sourceUs]. */
    fun tileAt(sourceUs: Long): Int = (sourceUs.coerceAtLeast(0) / intervalUs).coerceAtMost(count - 1L).toInt()

    fun tileLeft(tile: Int): Int = (tile % columns) * tileWidth
    fun tileTop(tile: Int): Int = (tile / columns) * tileHeight

    companion object {
        const val MAX_TILES = 100
        const val MIN_INTERVAL_US = 1_000_000L
        const val TILE_HEIGHT = 64
        const val DEFAULT_COLUMNS = 10

        /**
         * Layout for a source of [durationUs] whose frames are [frameWidth]×[frameHeight] after rotation:
         * at most [MAX_TILES] tiles, at least one second apart, [TILE_HEIGHT] pixels high.
         */
        fun forSource(durationUs: Long, frameWidth: Int, frameHeight: Int): FilmstripLayout {
            val duration = durationUs.coerceAtLeast(1)
            val interval = maxOf(MIN_INTERVAL_US, (duration + MAX_TILES - 1) / MAX_TILES)
            val count = ((duration + interval - 1) / interval).toInt().coerceIn(1, MAX_TILES)
            val aspect = if (frameWidth > 0 && frameHeight > 0) frameWidth.toDouble() / frameHeight else 16.0 / 9
            val width = (TILE_HEIGHT * aspect).toInt().coerceIn(TILE_HEIGHT / 4, TILE_HEIGHT * 3)
            return FilmstripLayout(interval, count, width, TILE_HEIGHT)
        }

        private const val MAGIC = 0x56465331 // "VFS1"
        private const val FORMAT = 1

        /** Writes the layout header followed by the sprite's JPEG bytes. */
        fun encode(layout: FilmstripLayout, jpeg: ByteArray): ByteArray {
            val bytes = ByteArrayOutputStream(jpeg.size + 32)
            DataOutputStream(bytes).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(FORMAT)
                out.writeLong(layout.intervalUs)
                out.writeInt(layout.count)
                out.writeInt(layout.tileWidth)
                out.writeInt(layout.tileHeight)
                out.writeInt(layout.columns)
                out.writeInt(jpeg.size)
                out.write(jpeg)
            }
            return bytes.toByteArray()
        }

        /** Reads what [encode] wrote; throws [IOException] if the data is not a filmstrip file. */
        fun decode(input: InputStream): Pair<FilmstripLayout, ByteArray> = DataInputStream(input).use { data ->
            if (data.readInt() != MAGIC || data.readInt() != FORMAT) throw IOException("not a VEDIT filmstrip file")
            val interval = data.readLong()
            val count = data.readInt()
            val w = data.readInt()
            val h = data.readInt()
            val columns = data.readInt()
            val size = data.readInt()
            if (interval <= 0 || count !in 1..MAX_TILES || w !in 1..4096 || h !in 1..4096 || columns !in 1..MAX_TILES || size !in 1..64_000_000) {
                throw IOException("damaged filmstrip header")
            }
            val jpeg = ByteArray(size)
            data.readFully(jpeg)
            FilmstripLayout(interval, count, w, h, columns) to jpeg
        }
    }
}
