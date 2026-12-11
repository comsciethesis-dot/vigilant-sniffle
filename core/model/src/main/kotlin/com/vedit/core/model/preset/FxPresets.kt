package com.vedit.core.model.preset

import com.vedit.core.model.effect.EffectRegistry
import com.vedit.core.model.transition.Transition
import com.vedit.core.model.transition.TransitionRegistry
import kotlinx.serialization.Serializable

/** A saved effect (FX-11): the effect and its settings, without keyframes; a colour preset (COL-07) keeps its LUT too. */
@Serializable
data class EffectPreset(val name: String, val effectId: String, val values: Map<String, Double>, val lutId: String? = null) {
    /** False for an effect this version doesn't know (kept in the file, not offered). */
    val usable: Boolean get() = EffectRegistry.byId(effectId) != null
}

/** A saved transition (FX-11): kind, length, easing, settings and sound crossfade; its clip ids are blank. */
@Serializable
data class TransitionPreset(val name: String, val transition: Transition) {
    val usable: Boolean get() = TransitionRegistry.byId(transition.typeId) != null
}

/** The owner's effect and transition presets, offered in every project. */
@Serializable
data class FxPresets(
    val effects: List<EffectPreset> = emptyList(),
    val transitions: List<TransitionPreset> = emptyList(),
) {
    /** "[base] 1", "[base] 2", …: the first name not used yet among [taken]. */
    companion object {
        fun freshName(base: String, taken: Collection<String>): String {
            var n = 1
            while ("$base $n" in taken) n++
            return "$base $n"
        }
    }
}
