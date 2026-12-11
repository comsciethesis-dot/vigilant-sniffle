package com.vedit.core.model.transition

/** The tabs of the Transitions panel. */
enum class TransitionGroup(val label: String) { BASIC("Basic"), SLIDE("Slide"), WIPE("Wipe"), CAMERA("Camera") }

/** One setting of a transition: a number in a range, or a choice among [options] (stored as the option's index). */
data class TransitionSetting(
    val key: String,
    val label: String,
    val default: Double,
    val min: Double = 0.0,
    val max: Double = 100.0,
    val options: List<String> = emptyList(),
    val unit: String = "%",
) {
    val isChoice: Boolean get() = options.isNotEmpty()

    fun clamp(v: Double): Double =
        if (isChoice) v.toInt().coerceIn(0, options.lastIndex).toDouble() else v.coerceIn(min, max)
}

/**
 * A kind of transition (FX-09, FX-10). [shader] is the number the compositor's transition shader switches on
 * (`TransitionGlsl` in `:engine:render`); it never changes once released, since it is how the picture is drawn.
 */
data class TransitionDef(
    val id: String,
    val name: String,
    val group: TransitionGroup,
    val shader: Int,
    val description: String,
    val settings: List<TransitionSetting> = emptyList(),
) {
    val defaults: Map<String, Double> get() = settings.associate { it.key to it.default }

    /** [values] with every setting present (defaults for the missing ones) and in range; unknown keys are dropped. */
    fun normalized(values: Map<String, Double>): Map<String, Double> =
        settings.associate { s -> s.key to s.clamp(values[s.key] ?: s.default) }

    fun setting(key: String): TransitionSetting? = settings.firstOrNull { it.key == key }
}

/** The built-in transitions (FX-09: fades and dissolves; FX-10: slide, wipe, zoom, spin, blur, glitch, whip pan). */
object TransitionRegistry {
    const val DIRECTION = "direction"
    const val SOFTNESS = "softness"
    const val STRENGTH = "strength"

    /** Left, Right, Up, Down: the way the picture moves or the wipe travels. */
    val DIRECTIONS = listOf("Left", "Right", "Up", "Down")

    private fun direction(default: Int = 0) = TransitionSetting(DIRECTION, "Direction", default.toDouble(), options = DIRECTIONS)
    private fun softness(default: Double) = TransitionSetting(SOFTNESS, "Softness", default)
    private fun strength(default: Double) = TransitionSetting(STRENGTH, "Strength", default)

    val ALL: List<TransitionDef> = listOf(
        TransitionDef("crossfade", "Crossfade", TransitionGroup.BASIC, 0, "The two pictures mix evenly."),
        TransitionDef("fade", "Fade", TransitionGroup.BASIC, 1, "The first clip fades out, then the second fades in; what is below the track shows between them."),
        TransitionDef("dissolve", "Dissolve", TransitionGroup.BASIC, 2, "The second clip appears in fine random specks.", listOf(softness(30.0))),
        TransitionDef("dip_black", "Dip to Black", TransitionGroup.BASIC, 3, "Fades to black, then from black into the second clip."),
        TransitionDef("dip_white", "Dip to White", TransitionGroup.BASIC, 4, "Fades to white, then from white into the second clip."),
        TransitionDef("slide", "Slide", TransitionGroup.SLIDE, 5, "The second clip slides in over the first.", listOf(direction())),
        TransitionDef("push", "Push", TransitionGroup.SLIDE, 6, "The second clip pushes the first out of the frame.", listOf(direction())),
        TransitionDef("whip_pan", "Whip Pan", TransitionGroup.SLIDE, 7, "A fast push blurred along its motion, like a quick camera swing.", listOf(direction(), strength(60.0))),
        TransitionDef("wipe", "Wipe", TransitionGroup.WIPE, 8, "A straight edge crosses the frame and reveals the second clip.", listOf(direction(1), softness(10.0))),
        TransitionDef("clock_wipe", "Clock Wipe", TransitionGroup.WIPE, 9, "A hand sweeps clockwise from twelve o'clock.", listOf(softness(5.0))),
        TransitionDef("circle", "Circle", TransitionGroup.WIPE, 10, "A circle opens from the centre.", listOf(softness(10.0))),
        TransitionDef("zoom_in", "Zoom In", TransitionGroup.CAMERA, 11, "Zooms into the first clip and lands on the second.", listOf(strength(60.0))),
        TransitionDef("zoom_out", "Zoom Out", TransitionGroup.CAMERA, 12, "The first clip shrinks away in front of the second.", listOf(strength(60.0))),
        TransitionDef("spin", "Spin", TransitionGroup.CAMERA, 13, "The picture turns while the clips change; Strength sets how far (up to a full half turn).", listOf(strength(60.0))),
        TransitionDef("blur", "Blur", TransitionGroup.CAMERA, 14, "The first clip blurs away and the second comes into focus.", listOf(strength(60.0))),
        TransitionDef("glitch", "Glitch", TransitionGroup.CAMERA, 15, "Torn, colour-shifted bands flicker between the clips.", listOf(strength(60.0))),
    )

    private val byId: Map<String, TransitionDef> = ALL.associateBy { it.id }

    fun byId(id: String): TransitionDef? = byId[id]

    fun inGroup(g: TransitionGroup): List<TransitionDef> = ALL.filter { it.group == g }

    fun search(query: String): List<TransitionDef> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return ALL.filter { it.name.lowercase().contains(q) }
    }

    /** A new transition's length when the clips allow it. */
    const val DEFAULT_DURATION_US = 500_000L
    /** The shortest transition. */
    const val MIN_DURATION_US = 100_000L
    /** The longest transition, whatever the clips' lengths. */
    const val MAX_DURATION_US = 5_000_000L
}
