package com.vedit.core.model.effect

import com.vedit.core.model.VLog
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.timeline.Clip
import kotlinx.serialization.Serializable

/** What an effect clip changes (FX-02, adjustment tracks). Layers above the effect's track are never changed. */
@Serializable
enum class EffectTarget(val label: String) {
    /** Everything under the Effects track, composited first, then changed (the default). */
    ALL_BELOW("All layers below"),
    /** Only the main (bottom) video track's picture, before it is composited. */
    MAIN_TRACK("Main track only"),
    /** Only the picture of one chosen track below the Effects track, before it is composited. */
    ONE_LAYER("One layer"),
}

/**
 * The video effect of an effect clip (FX-01, schema v10). [values] holds the effect's settings ([EffectSetting]
 * keys) when the clip has no keyframes; keyframes hold them otherwise (KF-05). [seed] fixes the effect's random
 * pattern for this clip; [timeOffsetUs] is the effect time at the clip's start, so a split clip's right part carries
 * on where the left part stopped. [disabled] marks an effect this version doesn't know (from a newer version): the
 * clip stays, draws nothing, and keeps its id and values so nothing is lost.
 */
@Serializable
data class VideoEffect(
    val effectId: String,
    val values: Map<String, Double> = emptyMap(),
    val target: EffectTarget = EffectTarget.ALL_BELOW,
    /** The track of [EffectTarget.ONE_LAYER]. */
    val targetTrackId: String? = null,
    val seed: Int = 0,
    val timeOffsetUs: Long = 0,
    val disabled: Boolean = false,
    /**
     * The `.cube` LUT of a colour clip (COL-06), by its id in the app's LUT library (`LutStore`), or null for none. Its
     * intensity is the `lut.amount` setting. Schema v12.
     */
    val lutId: String? = null,
) {
    val def: EffectDef? get() = if (disabled) null else EffectRegistry.byId(effectId)

    /** This effect with an unknown id turned into a disabled one, with a log entry; known ids with clean values. */
    fun sanitized(): VideoEffect {
        val d = EffectRegistry.byId(effectId)
        if (d == null) {
            if (!disabled) VLog.w("Effects", "Unknown effect \"$effectId\": the clip is kept but draws nothing.")
            return copy(disabled = true)
        }
        return copy(values = d.normalized(values), disabled = false)
    }

    companion object {
        /** A new effect [def] with its default settings. */
        fun of(def: EffectDef, seed: Int, target: EffectTarget = EffectTarget.ALL_BELOW, targetTrackId: String? = null) =
            VideoEffect(def.id, def.defaults, target, targetTrackId, seed)

        /** The seed of a new effect clip with id [clipId]. */
        fun seedFor(clipId: String): Int = clipId.hashCode() * 31 + 17
    }
}

/**
 * The registry of every video effect (FX-01..FX-07, FX-12, FX-14), group by group: the owner's 52 effects in 9 groups,
 * each group followed by its new effects of the second set ([EffectCatalogD]), then the 20 Style effects
 * ([EffectCatalogE]) the 12 body effects ([EffectCatalogF]) and the 8 pose effects ([EffectCatalogG]): 103 in all. The library lists [LIBRARY] (83).
 */
object EffectRegistry {
    private val FIRST: List<List<EffectDef>> = listOf(
        EffectCatalogA.BASIC, EffectCatalogA.LENS, EffectCatalogA.RETRO,
        EffectCatalogB.GLITCH, EffectCatalogB.MOTION, EffectCatalogB.DISTORT,
        EffectCatalogC.SPLIT, EffectCatalogC.LIGHT, EffectCatalogC.PARTY,
    )

    val ALL: List<EffectDef> = FIRST.flatMap { list -> list + EffectCatalogD.of(list.first().group) } + EffectCatalogE.ALL + EffectCatalogF.ALL + EffectCatalogG.ALL

    private val byId: Map<String, EffectDef> = (ALL + ColorDefs.ALL).associateBy { it.id }

    init {
        require(byId.size == ALL.size + ColorDefs.ALL.size) { "two effects share an id" }
    }

    /** An effect of the library or a colour tool ([ColorDefs]: Adjust, Chroma key), by id. */
    fun byId(id: String?): EffectDef? = id?.let { byId[it] }

    fun inGroup(group: EffectGroup): List<EffectDef> = ALL.filter { it.group == group }

    /** The Effects library's effects: all but the body effects, which only a video clip's Style tab offers. */
    val LIBRARY: List<EffectDef> = ALL.filter { it.group != EffectGroup.BODY }

    /** Effects whose name contains [query] (case and spaces ignored), in registry order; all for a blank query. */
    fun search(query: String): List<EffectDef> {
        val q = query.lowercase().filter { !it.isWhitespace() }
        if (q.isEmpty()) return LIBRARY
        return LIBRARY.filter { it.name.lowercase().filter { c -> !c.isWhitespace() }.contains(q) }
    }

    /**
     * What effect clip [clip] draws at timeline time [timeUs] on a canvas of [aspect] (width / height), or null
     * when it draws nothing (not an effect clip, a disabled one, or outside the clip). Preview and export both
     * call this from Compositor.renderFrame.
     */
    fun driveAt(clip: Clip, timeUs: Long, aspect: Double): Pair<EffectDef, EffectDrive>? {
        val fx = clip.videoEffect ?: return null
        val def = fx.def ?: return null
        if (!clip.covers(timeUs)) return null
        val values = def.normalized(clip.valuesAt(timeUs).params)
        val local = timeUs - clip.startUs
        val input = DriveInput(def, values, fx.timeOffsetUs + local, clip.durationUs, fx.seed, aspect,
            progress = if (clip.durationUs > 0) local.toDouble() / clip.durationUs else 0.0)
        return def to def.drive(input)
    }
}
