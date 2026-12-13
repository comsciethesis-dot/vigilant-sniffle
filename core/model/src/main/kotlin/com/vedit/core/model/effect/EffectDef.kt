package com.vedit.core.model.effect

import kotlin.math.PI

/** The effect groups, in the order of the panel's tabs. */
enum class EffectGroup(val label: String) {
    BASIC("Basic"), LENS("Lens"), RETRO("Retro"), GLITCH("Glitch"), MOTION("Motion"),
    DISTORT("Distort"), SPLIT("Split"), LIGHT("Light"), PARTY("Party"),
    /** FX-14: the twenty looks of a clip's Style › Video effects tab ([EffectCatalogE]). */
    STYLE("Style"),
    /**
     * FX-15: effects that follow the person in a video clip ([EffectCatalogF]). They need the clip's person matte, so they
     * are offered only in a video clip's Style › Body effects tab, never in the Effects library.
     */
    BODY("Body"),
    ;

    companion object {
        /** The groups of the Effects library (editor panel and Effects Studio), in order: every group but Body. */
        val LIBRARY: List<EffectGroup> = entries.filter { it != BODY }
    }
}

/** Particle looks drawn by the shared particle system ([Particles]). */
enum class ParticleKind { SPARKLE, DUST, CONFETTI, SNOW, RAIN }

/**
 * What one effect needs at a moment, worked out on the CPU (FX-01): up to 16 numbers for its shader passes
 * ([p]), the noise step ([step]: the random pattern changes when it does), and [flash], the change of overall
 * brightness the effect applies (−1..1; the five flashing effects only), which the flash limit is tested on.
 */
class EffectDrive(val p: FloatArray, val step: Int, val flash: Float)

/**
 * The inputs of [EffectDef.drive]: the effect's typed values at this moment ([values], see [EffectSetting]),
 * the time since the effect clip began ([localUs], continuing across a split) and its length, the clip's seed,
 * and the canvas aspect ratio (width / height). Nothing else: no wall clock and no frame rate, so every
 * playback and the export draw the same (rule 4 of the owner's brief).
 */
class DriveInput(
    val def: EffectDef,
    val values: Map<String, Double>,
    val localUs: Long,
    val durationUs: Long,
    val seed: Int,
    val aspect: Double,
    /** How far through this effect clip the moment is, 0..1 (Slow Zoom). */
    val progress: Double = if (durationUs > 0) (localUs.toDouble() / durationUs).coerceIn(0.0, 1.0) else 0.0,
) {
    val seconds: Double get() = localUs / 1_000_000.0

    /** Number or angle [id] in its own units. */
    fun n(id: String): Double = values[id] ?: when (val s = def.setting(id)) {
        is EffectSetting.Number -> s.default
        is EffectSetting.Angle -> s.default
        else -> error("${def.id} has no number setting $id")
    }

    /** Number [id] as 0..1 of its range. */
    fun u(id: String): Double {
        val s = def.setting(id) as EffectSetting.Number
        return ((n(id) - s.min) / (s.max - s.min)).coerceIn(0.0, 1.0)
    }

    /** Angle [id] in radians. */
    fun rad(id: String): Double = n(id) * PI / 180.0

    fun choice(id: String): Int {
        val s = def.setting(id) as EffectSetting.Choice
        return (values[s.key] ?: s.default.toDouble()).toInt().coerceIn(0, s.options.lastIndex)
    }

    fun colour(id: String): DoubleArray = doubleArrayOf(values["$id.r"] ?: 1.0, values["$id.g"] ?: 1.0, values["$id.b"] ?: 1.0)

    fun point(id: String): DoubleArray = doubleArrayOf(values["$id.x"] ?: 0.5, values["$id.y"] ?: 0.5)
}

/** Builds an [EffectDrive]: `out(0, a)` writes slot 0 and so on. */
class DriveBuilder {
    val p = FloatArray(16)
    var step = 0
    var flash = 0f
    operator fun set(i: Int, v: Double) { p[i] = v.toFloat() }
    fun build() = EffectDrive(p, step, flash)
}

/**
 * One video effect of the registry (FX-01): its stable [id] (stored in projects), its [name] (exact, as the
 * owner listed it), [group], a one-line [description] (docs/EFFECTS.md), its 1 to 3 typed [settings], and
 * [drive], which turns the settings at a moment into what the effect's shader passes draw with. The passes
 * themselves are GLSL in `:engine:render` (`EffectPasses`), keyed by [id]. [flashing] marks the effects that
 * change the overall brightness quickly; they keep to [Flashes]. [particles] draws the shared particle system
 * on top of the passes.
 */
class EffectDef(
    val id: String,
    val name: String,
    val group: EffectGroup,
    val description: String,
    val settings: List<EffectSetting>,
    val flashing: Boolean = false,
    val particles: ParticleKind? = null,
    /** Effects that move the picture (motion, distortion): pictures under the layer may show at its edges. */
    val movesPicture: Boolean = false,
    /**
     * Colour tools (COL-01..COL-07, VID-11) have many settings and their own panel and shader, so they may have more
     * than three; they are not in the effects library ([EffectRegistry.ALL]).
     */
    val manySettings: Boolean = false,
    /** FX-16: a pose effect, drawn from the clip's tracked body points (`Clip.pose`) rather than its person matte. */
    val pose: Boolean = false,
    private val driver: DriveBuilder.(DriveInput) -> Unit,
) {
    init {
        require(settings.size in 1..3 || (manySettings && settings.isNotEmpty())) { "$id has ${settings.size} settings; 1 to 3 allowed" }
        require(settings.map { it.id }.toSet().size == settings.size) { "$id has two settings with one id" }
    }

    fun setting(id: String): EffectSetting? = settings.firstOrNull { it.id == id }

    /** A body effect (FX-15): draws only with the person matte of the clip it is on. */
    val needsBody: Boolean get() = group == EffectGroup.BODY && !pose

    /** A pose effect (FX-16): draws only with the tracked pose of the clip it is on. */
    val needsPose: Boolean get() = pose

    /** Every storage key of every setting with its default. */
    val defaults: Map<String, Double> by lazy { settings.fold(emptyMap()) { m, s -> m + s.defaults } }

    /** [values] with every key of this effect present and in range; unknown keys are dropped. */
    fun normalized(values: Map<String, Double>): Map<String, Double> {
        val out = LinkedHashMap<String, Double>()
        for (s in settings) for (k in s.keys) out[k] = s.clamp(k, values[k] ?: s.defaults.getValue(k))
        return out
    }

    fun drive(input: DriveInput): EffectDrive = DriveBuilder().apply { driver(input) }.build()
}
