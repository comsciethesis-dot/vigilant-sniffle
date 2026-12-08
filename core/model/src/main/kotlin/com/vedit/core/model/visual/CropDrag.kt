package com.vedit.core.model.visual

/** Which crop corner the finger holds. */
enum class CropCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_RIGHT, BOTTOM_LEFT }

/**
 * Crop handles on the preview (VID-03), in upright-picture fractions. Pure: the editor converts the
 * finger to picture coordinates with [LayerGeometry.toQuad] and [LayerGeometry.toPicture] first.
 */
object CropDrag {
    /** The corner of [crop] within [slop] (picture fractions) of [p], nearest first; null if none. */
    fun cornerAt(crop: CropRect, p: Pt, slopX: Double, slopY: Double): CropCorner? = CropCorner.entries
        .map { it to corner(crop, it) }
        .filter { (_, c) -> kotlin.math.abs(c.x - p.x) <= slopX && kotlin.math.abs(c.y - p.y) <= slopY }
        .minByOrNull { (_, c) -> (c.x - p.x) * (c.x - p.x) + (c.y - p.y) * (c.y - p.y) }?.first

    fun corner(crop: CropRect, which: CropCorner): Pt = when (which) {
        CropCorner.TOP_LEFT -> Pt(crop.left, crop.top)
        CropCorner.TOP_RIGHT -> Pt(crop.right, crop.top)
        CropCorner.BOTTOM_RIGHT -> Pt(crop.right, crop.bottom)
        CropCorner.BOTTOM_LEFT -> Pt(crop.left, crop.bottom)
    }

    /**
     * Moves [which] to [to], keeping the opposite corner fixed. With an aspect ([aspectW]:[aspectH] in
     * pixels of a [pictureWidth]×[pictureHeight] picture) the height follows the width, shrinking both
     * if the result would leave the picture. Never smaller than [CropRect.MIN_SIZE].
     */
    fun dragCorner(crop: CropRect, which: CropCorner, to: Pt, pictureWidth: Int, pictureHeight: Int, aspectW: Int? = null, aspectH: Int? = null): CropRect {
        val anchor = corner(crop, opposite(which))
        val right = which == CropCorner.TOP_RIGHT || which == CropCorner.BOTTOM_RIGHT
        val down = which == CropCorner.BOTTOM_RIGHT || which == CropCorner.BOTTOM_LEFT
        val maxW = if (right) 1 - anchor.x else anchor.x
        val maxH = if (down) 1 - anchor.y else anchor.y
        var w = (if (right) to.x - anchor.x else anchor.x - to.x).coerceIn(CropRect.MIN_SIZE, maxW.coerceAtLeast(CropRect.MIN_SIZE))
        var h = (if (down) to.y - anchor.y else anchor.y - to.y).coerceIn(CropRect.MIN_SIZE, maxH.coerceAtLeast(CropRect.MIN_SIZE))
        if (aspectW != null && aspectH != null) {
            // Height in picture fractions for this width: (h * picH) / (w * picW) = aspectH / aspectW.
            val ratio = aspectH.toDouble() / aspectW * pictureWidth / pictureHeight
            h = w * ratio
            if (h > maxH) { h = maxH; w = h / ratio }
        }
        val l = if (right) anchor.x else anchor.x - w
        val t = if (down) anchor.y else anchor.y - h
        return CropRect(l, t, l + w, t + h).clamped()
    }

    /** Moves the whole crop by [dx], [dy] (picture fractions), kept inside the picture. */
    fun move(crop: CropRect, dx: Double, dy: Double): CropRect {
        val mx = dx.coerceIn(-crop.left, 1 - crop.right)
        val my = dy.coerceIn(-crop.top, 1 - crop.bottom)
        return CropRect(crop.left + mx, crop.top + my, crop.right + mx, crop.bottom + my)
    }

    private fun opposite(c: CropCorner) = CropCorner.entries[(c.ordinal + 2) % 4]
}
