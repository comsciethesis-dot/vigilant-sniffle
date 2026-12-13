package com.vedit.engine.render.text

import com.vedit.core.model.text.anim.EstimatedWordTiming
import com.vedit.core.model.text.anim.WordTimingSource
import android.opengl.GLES30
import com.vedit.core.model.text.anim.AnimFrame
import com.vedit.core.model.text.anim.Box
import com.vedit.core.model.text.anim.PieceUnit
import com.vedit.core.model.text.anim.CellBlinds
import com.vedit.core.model.text.anim.CellMask
import com.vedit.core.model.text.anim.Mask
import com.vedit.core.model.text.anim.PieceFrame
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.text.anim.TextAnimator
import com.vedit.core.model.text.anim.TextPieces
import com.vedit.core.model.visual.Transform3D
import com.vedit.engine.render.gl.EffectProgram
import com.vedit.engine.render.gl.PieceEffects

/** An animated text ready to draw at one moment: its layout pieces and the evaluated frame. */
internal class AnimatedText(val spec: TextSpec, val pieces: TextPieces, val frame: AnimFrame, val animation: TextAnimation)

/**
 * Draws animated text piece by piece on the GPU (TXT-07), for Compositor.renderFrame (preview and export) and
 * the panel's tiles, so both show the same thing. Order, bottom to top: the background box (one piece that
 * follows the whole text's movement and fades with In and Out), caption highlight boxes, every piece's glow or
 * shadow copy (echo), every piece's back (glow, shadow, outline), then every piece's letters and the caption
 * highlight colour on them. Depth-sorted presets (Donut) draw each piece whole, back to front, instead.
 * Draws into the framebuffer that is bound, with premultiplied blending; must be used on its GL thread.
 */
internal class AnimatedTextDrawer(private val renderer: TextRenderer) {
    private val effects = EffectProgram()
    private val atlases = AnimTextTextures(renderer)

    /** The em of the text being drawn (reference units), for the TXT-13 wave length and glitch slices. */
    private var emNow = 1.0

    /**
     * [anim] for [spec] at [localUs] of [durationUs], or null when it looks exactly as without animation at
     * this moment (the caller then draws the plain text); with [always], the frame even then (tiles).
     */
    fun evaluate(
        spec: TextSpec, anim: TextAnimation?, localUs: Long, durationUs: Long, seed: Int, canvasW: Int, canvasH: Int, always: Boolean = false,
        timing: WordTimingSource = EstimatedWordTiming,
    ): AnimatedText? {
        val unit = TextAnimator.unitFor(anim) ?: if (always) PieceUnit.WHOLE else return null
        val a = anim ?: TextAnimation()
        val (cw, ch) = TextRenderer.canvasInReference(canvasW, canvasH)
        val pieces = renderer.pieces(spec, unit, cw, ch)
        val frame = TextAnimator.evaluate(a, pieces, localUs, durationUs, seed, timing)
        return if (frame.normal && !always) null else AnimatedText(spec, pieces, frame, a)
    }

    /**
     * Draws [a]. [base] takes block reference units to clip space (4×4, column-major); [scale] is about how
     * many pixels one reference unit covers on screen, for the atlas resolution.
     */
    fun draw(a: AnimatedText, base: DoubleArray, scale: Float, maxTextureSize: Int) {
        val block = renderer.block(a.spec)
        val k = TextRenderer.rasterScale(scale, block.width, block.height)
        val tex = atlases.get(a.spec, a.pieces, k, minOf(TextRenderer.MAX_SIDE, maxTextureSize))
        val f = a.frame
        emNow = a.pieces.em
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        // With whole-text presets the one piece carries the box (its cell is the block, grown on every side).
        val boxFrame = f.box?.let { it to false } ?: f.pieces.firstOrNull()?.takeIf { a.pieces.unit == PieceUnit.WHOLE }?.let { it to true }
        boxFrame?.let { (p, grown) -> drawBox(p, block, base, if (grown) a.pieces.pieces[0].cell else null) }
        val hl = a.animation.highlightColor.toInt()
        for (h in f.highlightBoxes) {
            val r = (0.18 * a.pieces.em).toFloat()
            val m = Transform3D.multiply(base, h.matrix)
            // Corner radius relative to the box: about a fifth of the text height.
            val w = Transform3D.apply(h.matrix, 1.0, 0.0).x - Transform3D.apply(h.matrix, 0.0, 0.0).x
            val hh = Transform3D.apply(h.matrix, 0.0, 1.0).y - Transform3D.apply(h.matrix, 0.0, 0.0).y
            effects.drawSolid(hl, (r / maxOf(1e-6, kotlin.math.abs(w))).toFloat().coerceAtMost(0.5f), (r / maxOf(1e-6, kotlin.math.abs(hh))).toFloat().coerceAtMost(0.5f), clip(m), PieceEffects(opacity = h.opacity.toFloat()))
        }
        if (f.depthSorted) {
            for (p in f.pieces) { drawEcho(p, tex, base); drawBack(p, tex, base); drawFront(p, tex, base, hl) }
        } else {
            for (p in f.pieces) drawEcho(p, tex, base)
            for (p in f.pieces) drawBack(p, tex, base)
            for (p in f.pieces) drawFront(p, tex, base, hl)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /**
     * The box: a rounded rectangle over the text with the style's colour and opacity, moved, masked and
     * faded like the whole text. In letter, word or line presets the box does not split: it is shown once,
     * fading in over the In and out over the Out, and follows only whole-text movements (DECISIONS.md).
     */
    private fun drawBox(p: PieceFrame, block: TextBlock, base: DoubleArray, cell: Box?) {
        val r = block.boxRect ?: return
        val s = block.spec.style
        if (p.opacity <= 0.0) return
        // The box as a part of the frame's cell (the block, or the whole-text piece's grown cell).
        val c = cell ?: Box(0.0, 0.0, block.width.toDouble(), block.height.toDouble())
        val ox = (r.left - c.x) / c.w; val oy = (r.top - c.y) / c.h; val sw = r.width() / c.w; val sh = r.height() / c.h
        val m = Transform3D.multiply(p.matrix, Transform3D.rectFromUnit(ox, oy, sw, sh))
        val argb = (((s.boxColor ushr 24) and 0xFF) * s.boxOpacity.coerceIn(0.0, 1.0)).toInt() shl 24 or (s.boxColor and 0xFFFFFF).toInt()
        val fx = effectsOf(p, 0f, maskIn(p.mask, ox, oy, sw, sh), blindsIn(p.blinds, ox, oy, sw, sh))
        effects.drawSolid(argb, (block.boxRadius / r.width()).coerceAtMost(0.5f), (block.boxRadius / r.height()).coerceAtMost(0.5f), clip(Transform3D.multiply(base, m)), fx)
    }

    private fun drawEcho(p: PieceFrame, tex: PieceTextures, base: DoubleArray) {
        val e = p.echo ?: return
        if (e.opacity <= 0.0) return
        val cell = tex.cell(p.piece.index) ?: return
        val m = Transform3D.multiply(base, Transform3D.multiply(Transform3D.translate(e.dx, e.dy), p.matrix))
        val fx = effectsOf(p, (e.blur * tex.scale).toFloat(), tex = tex).copy(
            opacity = e.opacity.coerceIn(0.0, 1.0).toFloat(), mul = 1f, whiten = 0f, tint = 0f,
            recolor = if (e.white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
        )
        effects.drawAtlas(tex.front, tex.width, tex.height, cell, clip(m), fx)
    }

    private fun drawBack(p: PieceFrame, tex: PieceTextures, base: DoubleArray) {
        if (tex.back == 0 || p.opacity <= 0.0) return
        val cell = tex.cell(p.piece.index) ?: return
        effects.drawAtlas(tex.back, tex.width, tex.height, cell, clip(Transform3D.multiply(base, p.matrix)), effectsOf(p, (p.blur * tex.scale).toFloat(), tex = tex).copy(tint = 0f))
    }

    private fun drawFront(p: PieceFrame, tex: PieceTextures, base: DoubleArray, highlight: Int) {
        if (p.opacity <= 0.0) return
        val cell = tex.cell(p.piece.index) ?: return
        val m = clip(Transform3D.multiply(base, p.matrix))
        val fx = effectsOf(p, (p.blur * tex.scale).toFloat(), tex = tex)
        effects.drawAtlas(tex.front, tex.width, tex.height, cell, m, fx)
        if (p.highlight > 0.0) {
            // Captions: the letters again in the highlight colour, up to the wipe edge (karaoke).
            val x1 = if (p.wipeU >= Mask.OPEN) fx.mask[2] else minOf(fx.mask[2], p.wipeU.toFloat())
            val mask = floatArrayOf(fx.mask[0], fx.mask[1], x1, fx.mask[3])
            effects.drawAtlas(tex.front, tex.width, tex.height, cell, m, fx.copy(opacity = (fx.opacity * p.highlight).toFloat(), recolor = highlight, mask = mask, tint = 0f))
        }
    }

    /** [p]'s effects; with [tex], also its TXT-13 picture effects in that atlas's texels. */
    private fun effectsOf(p: PieceFrame, blurTexels: Float, mask: CellMask? = p.mask, blinds: CellBlinds? = p.blinds, tex: PieceTextures? = null): PieceEffects =
        withFx(p, tex, PieceEffects(
        opacity = p.opacity.coerceIn(0.0, 1.0).toFloat(),
        blur = blurTexels,
        mask = mask?.let { floatArrayOf(it.x0.toFloat(), it.y0.toFloat(), it.x1.toFloat(), it.y1.toFloat()) } ?: PieceEffects.OPEN_MASK,
        softX = mask?.softX?.toFloat() ?: 0f,
        softY = mask?.softY?.toFloat() ?: 0f,
        blindsCount = blinds?.count ?: 0,
        blindsAmount = blinds?.amount?.toFloat() ?: 1f,
        blindsVertical = blinds?.vertical ?: false,
        blindsScale = blinds?.scale?.toFloat() ?: 1f,
        blindsOffset = blinds?.offset?.toFloat() ?: 0f,
        mul = p.mul.toFloat(),
        whiten = p.whiten.toFloat(),
    ))

    private fun withFx(p: PieceFrame, tex: PieceTextures?, e: PieceEffects): PieceEffects {
        val f = p.fx
        if (tex == null || f.isNone) return e
        val k = tex.scale.toDouble()
        val em = emNow * k
        return e.copy(
            wave = (f.wave * k).toFloat(), wavePhase = (f.wavePhase - kotlin.math.floor(f.wavePhase)).toFloat(), waveLength = (WAVE_LENGTH_EM * em).toFloat(),
            glitch = (f.glitch * k).toFloat(), glitchStep = (f.glitchStep % 4096.0).toFloat(), glitchBand = (GLITCH_BAND_EM * em).toFloat(),
            split = (f.split * k).toFloat(), pixel = (f.pixel * k).toFloat(),
            tint = f.tint.toFloat(), hue = (((f.hue % 360.0) + 360.0) % 360.0).toFloat(),
        )
    }

    fun clearCaches() = atlases.clear()

    fun release() {
        atlases.clear()
        effects.release()
    }

    companion object {
        /** Wave length and glitch slice height of the TXT-13 effects, in ems of the text. */
        const val WAVE_LENGTH_EM = 1.2
        const val GLITCH_BAND_EM = 0.18

        /** [m] with depth flattened (z = 0), so nothing is clipped by the near or far plane. */
        fun clip(m: DoubleArray): FloatArray {
            val f = Transform3D.toFloats(m)
            f[2] = 0f; f[6] = 0f; f[10] = 0f; f[14] = 0f
            return f
        }

        /** A mask in a cell's unit coordinates re-expressed in the sub-rectangle (ox, oy, sw, sh) of that cell. */
        fun maskIn(m: CellMask?, ox: Double, oy: Double, sw: Double, sh: Double): CellMask? = m?.let {
            fun x(v: Double) = if (kotlin.math.abs(v) >= Mask.OPEN) v else (v - ox) / sw
            fun y(v: Double) = if (kotlin.math.abs(v) >= Mask.OPEN) v else (v - oy) / sh
            CellMask(x(it.x0), y(it.y0), x(it.x1), y(it.y1), it.softX / sw, it.softY / sh)
        }

        fun blindsIn(b: CellBlinds?, ox: Double, oy: Double, sw: Double, sh: Double): CellBlinds? = b?.let {
            if (it.vertical) it.copy(scale = sw * it.scale, offset = ox * it.scale + it.offset)
            else it.copy(scale = sh * it.scale, offset = oy * it.scale + it.offset)
        }
    }
}

/** Where an animated text block goes on the canvas: the same box and look as the plain text. */
internal object AnimatedTextGeometry {
    /**
     * Block reference units ([blockW]×[blockH]) to clip space for a text placed by [g] on a
     * [canvasW]×[canvasH] canvas: mirrored first when the look flips it, as the plain text's texture is.
     */
    fun base(g: com.vedit.core.model.visual.LayerGeometry, blockW: Double, blockH: Double, v: com.vedit.core.model.visual.ClipVisual, canvasW: Int, canvasH: Int): DoubleArray {
        var m = Transform3D.multiply(Transform3D.fromFloats(g.ndcMatrix(canvasW, canvasH)), Transform3D.scale(1 / blockW, 1 / blockH))
        if (v.flipH) m = Transform3D.multiply(m, Transform3D.multiply(Transform3D.translate(blockW, 0.0), Transform3D.scale(-1.0, 1.0)))
        if (v.flipV) m = Transform3D.multiply(m, Transform3D.multiply(Transform3D.translate(0.0, blockH), Transform3D.scale(1.0, -1.0)))
        return m
    }
}
