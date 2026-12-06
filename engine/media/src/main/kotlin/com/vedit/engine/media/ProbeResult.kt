package com.vedit.engine.media

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType

/** Outcome of inspecting a file the owner picked for import. */
sealed interface ProbeResult {
    data class Supported(
        val displayName: String,
        val type: MediaType,
        val metadata: MediaMetadata,
        val fingerprint: Fingerprint,
    ) : ProbeResult

    /** [reason] is the specific, owner-readable reason the file cannot be used. */
    data class Unsupported(val displayName: String, val reason: String) : ProbeResult
}
