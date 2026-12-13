package com.vedit.core.model.visual

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A point in canvas pixels (origin top-left, y down). */
data class Pt(val x: Double, val y: Double)

/**
 * Where a visual clip lands on the canvas (VID-02..VID-06): one rotated rectangle. The quad's unit
 * coordinates (u, v) run from 0,0 at the picture's top-left to 1,1 at its bottom-right, before flips.
 * The compositor draws exactly this quad ([toCanvas], [toPicture]) and the editor hit-tests and snaps
 * the same one, so what is touched is what is drawn. Pure and unit-tested.
 */
data class LayerGeometry(
    val centerX: Double,
    val centerY: Double,
    /** Displayed size of the cropped picture after fit and scale, in canvas pixels (before rotation). */
    val width: Double,
    val height: Double,
    /** Clockwise, degrees. */
    val rotation: Double,
    val crop: CropRect,
    val flipH: Boolean,
    val flipV: Boolean,
    /** Stabilization's turn of the picture inside the box (VID-16), degrees clockwise; see [ClipVisual.pictureTurn]. */
    val pictureTurn: Double = 0.0,
    /** Width over height of the upright picture, so [pictureTurn] turns pixels, not fractions. */
    val pictureAspect: Double = 1.0,
) {
    private val rad = Math.toRadians(rotation)
    private val c = cos(rad)
    private val s = sin(rad)
    private val turnRad = Math.toRadians(pictureTurn)
    private val tc = cos(turnRad)
    private val ts = sin(turnRad)

    /** Canvas position of the quad point (u, v). */
    fun toCanvas(u: Double, v: Double): Pt {
        val lx = (u - 0.5) * width
        val ly = (v - 0.5) * height
        return Pt(centerX + lx * c - ly * s, centerY + lx * s + ly * c)
    }

    /** The quad point (u, v) under canvas point [p]; inside the clip when both are in 0..1. */
    fun toQuad(p: Pt): Pt {
        val dx = p.x - centerX
        val dy = p.y - centerY
        val lx = dx * c + dy * s
        val ly = -dx * s + dy * c
        return Pt(lx / width + 0.5, ly / height + 0.5)
    }

    /**
     * Upright-picture coordinates (0..1, y down) shown at quad point (u, v): flip, then crop, then the stabilization
     * turn about the crop's centre (the picture shows turned clockwise by [pictureTurn] inside the box).
     */
    fun toPicture(u: Double, v: Double): Pt {
        val fu = if (flipH) 1 - u else u
        val fv = if (flipV) 1 - v else v
        if (pictureTurn == 0.0) return Pt(crop.left + fu * crop.width, crop.top + fv * crop.height)
        // In picture pixels (height 1): offset from the crop's centre, turned back by the turn.
        val qx = (fu - 0.5) * crop.width * pictureAspect
        val qy = (fv - 0.5) * crop.height
        val px = qx * tc + qy * ts
        val py = -qx * ts + qy * tc
        return Pt((crop.left + crop.right) / 2 + px / pictureAspect, (crop.top + crop.bottom) / 2 + py)
    }

    /** The quad point (u, v) that shows upright-picture point [p] (fractions): the inverse of [toPicture]. */
    fun quadOfPicture(p: Pt): Pt {
        val px = (p.x - (crop.left + crop.right) / 2) * pictureAspect
        val py = p.y - (crop.top + crop.bottom) / 2
        val qx = px * tc - py * ts
        val qy = px * ts + py * tc
        val fu = qx / (crop.width * pictureAspect) + 0.5
        val fv = qy / crop.height + 0.5
        return Pt(if (flipH) 1 - fu else fu, if (flipV) 1 - fv else fv)
    }

    /** Corners in order top-left, top-right, bottom-right, bottom-left (of the unrotated picture). */
    val corners: List<Pt> get() = listOf(toCanvas(0.0, 0.0), toCanvas(1.0, 0.0), toCanvas(1.0, 1.0), toCanvas(0.0, 1.0))

    /** Axis-aligned bounds of the rotated quad: left, top, right, bottom. */
    val bounds: DoubleArray
        get() {
            val cs = corners
            return doubleArrayOf(cs.minOf { it.x }, cs.minOf { it.y }, cs.maxOf { it.x }, cs.maxOf { it.y })
        }

    /** True if [p] (canvas pixels) is on the clip, with [slop] pixels of margin for fingers. */
    fun contains(p: Pt, slop: Double = 0.0): Boolean {
        val q = toQuad(p)
        val su = slop / width
        val sv = slop / height
        return q.x >= -su && q.x <= 1 + su && q.y >= -sv && q.y <= 1 + sv
    }

    /** True if the quad covers the whole canvas (to within half a pixel); only checked for right angles. */
    fun coversCanvas(canvasWidth: Int, canvasHeight: Int): Boolean {
        if (abs(rotation % 90.0) > 1e-6) return false
        val b = bounds
        return b[0] <= SLOP && b[1] <= SLOP && b[2] >= canvasWidth - SLOP && b[3] >= canvasHeight - SLOP
    }

    /**
     * Column-major 4×4 matrix taking (u, v) to normalized device coordinates for a [canvasWidth]×[canvasHeight]
     * viewport (x right, y up), as the vertex shader expects.
     */
    fun ndcMatrix(canvasWidth: Int, canvasHeight: Int): FloatArray {
        val o = toCanvas(0.0, 0.0)
        val ux = toCanvas(1.0, 0.0)
        val vy = toCanvas(0.0, 1.0)
        fun nx(x: Double) = x / canvasWidth * 2 - 1
        fun ny(y: Double) = 1 - y / canvasHeight * 2
        val ox = nx(o.x); val oy = ny(o.y)
        return affine(nx(ux.x) - ox, ny(ux.y) - oy, nx(vy.x) - ox, ny(vy.y) - oy, ox, oy)
    }

    /** Column-major 4×4 matrix taking (u, v) to upright-picture coordinates (flip and crop). */
    fun pictureMatrix(): FloatArray {
        val o = toPicture(0.0, 0.0)
        val a = toPicture(1.0, 0.0)
        val b = toPicture(0.0, 1.0)
        return affine(a.x - o.x, a.y - o.y, b.x - o.x, b.y - o.y, o.x, o.y)
    }

    companion object {
        private const val SLOP = 0.5

        /** x' = a x + c y + e; y' = b x + d y + f, as a column-major 4×4 float matrix. */
        fun affine(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double): FloatArray = floatArrayOf(
            a.toFloat(), b.toFloat(), 0f, 0f, c.toFloat(), d.toFloat(), 0f, 0f, 0f, 0f, 1f, 0f, e.toFloat(), f.toFloat(), 0f, 1f,
        )
    }
}

/** Builds [LayerGeometry] from a clip's [ClipVisual]: crop, then fit or fill, then scale, rotate and move. */
object VisualGeometry {
    /**
     * [pictureWidth]×[pictureHeight] is the upright picture (after the file's rotation). The cropped part is
     * fitted inside ([FitMode.FIT]) or made to fill ([FitMode.FILL]) the canvas, then scaled by
     * [ClipVisual.scale] (and stretched by [ClipVisual.scaleX] and [ClipVisual.scaleY]), rotated by [ClipVisual.rotation] about its centre and centred at ([ClipVisual.x],
     * [ClipVisual.y]) from the canvas centre.
     */
    fun layer(pictureWidth: Int, pictureHeight: Int, canvasWidth: Int, canvasHeight: Int, v: ClipVisual): LayerGeometry {
        require(pictureWidth > 0 && pictureHeight > 0) { "Picture size must be positive: ${pictureWidth}x$pictureHeight" }
        require(canvasWidth > 0 && canvasHeight > 0) { "Canvas size must be positive: ${canvasWidth}x$canvasHeight" }
        val crop = v.crop.clamped()
        val cw = pictureWidth * crop.width
        val ch = pictureHeight * crop.height
        val base = baseScale(cw, ch, canvasWidth.toDouble(), canvasHeight.toDouble(), v.fit)
        return LayerGeometry(
            centerX = canvasWidth / 2.0 + v.x * canvasWidth,
            centerY = canvasHeight / 2.0 + v.y * canvasHeight,
            width = cw * base * v.scale * v.scaleX,
            height = ch * base * v.scale * v.scaleY,
            rotation = v.rotation,
            crop = crop,
            flipH = v.flipH,
            flipV = v.flipV,
            pictureTurn = v.pictureTurn,
            pictureAspect = pictureWidth.toDouble() / pictureHeight,
        )
    }

    /**
     * A box of [width]×[height] canvas pixels at scale 1 (a text clip's laid-out text, TXT-05), scaled,
     * rotated, moved and flipped by [v] like any clip. Crop, fit and background don't apply to text.
     */
    fun box(width: Double, height: Double, canvasWidth: Int, canvasHeight: Int, v: ClipVisual): LayerGeometry = LayerGeometry(
        centerX = canvasWidth / 2.0 + v.x * canvasWidth,
        centerY = canvasHeight / 2.0 + v.y * canvasHeight,
        width = width * v.scale * v.scaleX,
        height = height * v.scale * v.scaleY,
        rotation = v.rotation,
        crop = CropRect.FULL,
        flipH = v.flipH,
        flipV = v.flipV,
    )

    /** Scale that fits ([FitMode.FIT]) or fills a w×h picture to the canvas. */
    fun baseScale(w: Double, h: Double, canvasW: Double, canvasH: Double, fit: FitMode): Double =
        if (fit == FitMode.FIT) min(canvasW / w, canvasH / h) else max(canvasW / w, canvasH / h)

    /** The upright size of a picture stored as [width]×[height] with a clockwise [rotationDegrees]. */
    fun upright(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> {
        val r = ((rotationDegrees % 360) + 360) % 360
        return if (r == 90 || r == 270) height to width else width to height
    }

    /**
     * A crop of aspect [aspectW]:[aspectH] (in pixels of a [pictureWidth]×[pictureHeight] picture), as large
     * as fits and centred on [around]'s centre, kept inside the picture. Null aspect: the whole picture.
     */
    fun presetCrop(pictureWidth: Int, pictureHeight: Int, aspectW: Int?, aspectH: Int?, around: CropRect = CropRect.FULL): CropRect {
        if (aspectW == null || aspectH == null) return CropRect.FULL
        val target = aspectW.toDouble() / aspectH
        val pictureAspect = pictureWidth.toDouble() / pictureHeight
        // Size in fractions of the picture: w/h in pixels must equal target.
        val (fw, fh) = if (target >= pictureAspect) 1.0 to pictureAspect / target else target / pictureAspect to 1.0
        val cx = ((around.left + around.right) / 2).coerceIn(fw / 2, 1 - fw / 2)
        val cy = ((around.top + around.bottom) / 2).coerceIn(fh / 2, 1 - fh / 2)
        return CropRect(cx - fw / 2, cy - fh / 2, cx + fw / 2, cy + fh / 2)
    }
}
