package com.vedit.core.model.text.anim

import com.vedit.core.model.VLog
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * A text's animations (TXT-07, schema v7): at most one each of In, Out, Loop and Captions, stored with a text
 * clip, or once per subtitle track for all its cues. Ids are [AnimPreset.id]s; null is None. Durations are
 * microseconds and are kept when the preset is None, so the bar remembers them. Animations never write into
 * keyframes: the compositor draws them on top of the keyframed look.
 */
@Serializable
data class TextAnimation(
    val inId: String? = null,
    val inUs: Long = DEFAULT_US,
    val outId: String? = null,
    val outUs: Long = DEFAULT_US,
    val loopId: String? = null,
    /** Loop speed factor, [MIN_SPEED]..[MAX_SPEED] (Slow to Fast). */
    val loopSpeed: Double = 1.0,
    val captionId: String? = null,
    /** Colour of Highlight Box, Simple Karaoke and Word Highlight (ARGB). */
    val highlightColor: Long = DEFAULT_HIGHLIGHT,
) {
    val isEmpty: Boolean get() = inId == null && outId == null && loopId == null && captionId == null

    fun idOf(tab: AnimTab): String? = when (tab) {
        AnimTab.IN -> inId; AnimTab.OUT -> outId; AnimTab.LOOP -> loopId; AnimTab.CAPTIONS -> captionId
    }

    fun with(tab: AnimTab, id: String?): TextAnimation = when (tab) {
        AnimTab.IN -> copy(inId = id); AnimTab.OUT -> copy(outId = id); AnimTab.LOOP -> copy(loopId = id); AnimTab.CAPTIONS -> copy(captionId = id)
    }

    /**
     * The In and Out lengths used on a text [clipUs] long: each preset's own length, scaled down together
     * when the two would be longer than the clip, so In plus Out never exceeds it.
     */
    fun effectiveDurations(clipUs: Long): Pair<Long, Long> {
        val i = if (inId != null) inUs.coerceAtLeast(0) else 0L
        val o = if (outId != null) outUs.coerceAtLeast(0) else 0L
        if (clipUs <= 0) return 0L to 0L
        if (i + o <= clipUs) return i to o
        val iScaled = (i.toDouble() * clipUs / (i + o)).toLong().coerceIn(0L, clipUs)
        return iScaled to (clipUs - iScaled)
    }

    /** With an In length of [us] on a clip [clipUs] long: kept within [MIN_US] and the room the Out leaves. */
    fun withIn(us: Long, clipUs: Long): TextAnimation {
        val room = clipUs - (if (outId != null) outUs else 0L)
        return copy(inUs = us.coerceAtMost(room).coerceAtLeast(MIN_US))
    }

    fun withOut(us: Long, clipUs: Long): TextAnimation {
        val room = clipUs - (if (inId != null) inUs else 0L)
        return copy(outUs = us.coerceAtMost(room).coerceAtLeast(MIN_US))
    }

    /** Values in range; unknown preset ids become None, with a log entry. */
    fun sanitized(): TextAnimation {
        fun known(tab: AnimTab, id: String?): String? {
            if (id == null) return null
            val p = TextAnimPresets.byId(id)
            if (p == null || p.tab != tab) {
                VLog.w(TAG, "Unknown ${tab.label} animation \"$id\" in the project: shown as None.")
                return null
            }
            return id
        }
        return copy(
            inId = known(AnimTab.IN, inId), outId = known(AnimTab.OUT, outId),
            loopId = known(AnimTab.LOOP, loopId), captionId = known(AnimTab.CAPTIONS, captionId),
            inUs = inUs.coerceIn(MIN_US, MAX_US), outUs = outUs.coerceIn(MIN_US, MAX_US),
            loopSpeed = if (loopSpeed.isFinite()) loopSpeed.coerceIn(MIN_SPEED, MAX_SPEED) else 1.0,
        )
    }

    companion object {
        const val DEFAULT_US = 500_000L
        const val MIN_US = 100_000L
        const val MAX_US = 600_000_000L
        const val MIN_SPEED = 0.5
        const val MAX_SPEED = 2.0
        const val DEFAULT_HIGHLIGHT = 0xFFFFD54FL
        private const val TAG = "TextAnimation"

        /** [a] with everything None becomes null, so texts without animations store nothing new. */
        fun normalized(a: TextAnimation?): TextAnimation? = a?.takeUnless { it.isEmpty }
    }
}

/** Every text animation preset (TXT-07 and TXT-13): 101 In, 71 Out, 54 Loop and 10 Captions, in the panel's order. */
object TextAnimPresets {
    val IN: List<AnimPreset> = InPresets.ALL + InFxPresets.ALL
    val OUT: List<AnimPreset> = OutPresets.ALL + OutFxPresets.ALL
    val LOOP: List<AnimPreset> = LoopPresets.ALL + LoopFxPresets.ALL
    val CAPTIONS: List<AnimPreset> = CaptionPresets.ALL
    val ALL: List<AnimPreset> = IN + OUT + LOOP + CAPTIONS

    private val byId: Map<String, AnimPreset> = ALL.associateBy { it.id }

    fun byId(id: String?): AnimPreset? = id?.let { byId[it] }

    fun of(tab: AnimTab): List<AnimPreset> = when (tab) { AnimTab.IN -> IN; AnimTab.OUT -> OUT; AnimTab.LOOP -> LOOP; AnimTab.CAPTIONS -> CAPTIONS }

    /** Presets whose name contains [query] (any case), across all four tabs in panel order. */
    fun search(query: String): List<AnimPreset> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        return ALL.filter { it.name.lowercase(Locale.ROOT).contains(q) }
    }
}
