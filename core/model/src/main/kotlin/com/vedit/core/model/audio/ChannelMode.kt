package com.vedit.core.model.audio

import kotlinx.serialization.Serializable

/**
 * How a clip's sound is put on the two output channels (AUD-06), after its source has become 48 kHz stereo.
 * [LEFT] and [RIGHT] are for a microphone that recorded on one side only.
 */
@Serializable
enum class ChannelMode(val label: String) {
    STEREO("Stereo"), MONO("Mono mix"), LEFT("Left only"), RIGHT("Right only");

    /** Applies the mode to one stereo frame. */
    inline fun map(l: Float, r: Float, write: (Float, Float) -> Unit) = when (this) {
        STEREO -> write(l, r)
        MONO -> { val m = (l + r) * 0.5f; write(m, m) }
        LEFT -> write(l, l)
        RIGHT -> write(r, r)
    }
}
