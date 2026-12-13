package com.vedit.engine.render.effects

import com.vedit.core.model.effect.EffectRegistry

/** One pass of an effect (FX-01). */
internal sealed interface FxPass {
    /** A full-frame shader: [body] defines `vec4 effect(vec2 c)` (see [EffectGlsl]). */
    class Frag(val body: String) : FxPass

    /** The shared Gaussian blur of the previous result along one axis; [radius] in canvas heights, from the drive slots. */
    class Blur(val horizontal: Boolean, val radius: (FloatArray) -> Float) : FxPass
}

/** Both blur passes with one [radius]. */
internal fun blur(radius: (FloatArray) -> Float): List<FxPass> = listOf(FxPass.Blur(true, radius), FxPass.Blur(false, radius))

internal fun frag(body: String): FxPass = FxPass.Frag(body)

/**
 * The shader passes of every effect in [EffectRegistry], keyed by effect id (FX-01). The slot meanings are
 * documented next to each effect in `:core:model` (EffectCatalogA/B/C). An effect with no passes (the particle
 * effects that only add particles) copies its input; the particle system draws on top.
 */
internal object EffectPasses {
    val ALL: Map<String, List<FxPass>> = PassesBasicLens.ALL + PassesRetroGlitch.ALL + PassesMotionDistort.ALL + PassesSplitLightParty.ALL + PassesExtra.ALL + PassesStyle.ALL + PassesBody.ALL + PassesPose.ALL

    fun of(id: String): List<FxPass> = ALL[id] ?: error("No shader passes for effect $id")

    /** Ids of the registry without passes (must be empty; tested). */
    fun missing(): List<String> = EffectRegistry.ALL.map { it.id }.filter { it !in ALL }
}
