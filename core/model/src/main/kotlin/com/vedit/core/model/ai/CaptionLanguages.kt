package com.vedit.core.model.ai

/**
 * The languages Auto captions offers with a multilingual Whisper (AI-03). Codes are Whisper's own; "" is Auto: the
 * language heard in the longest stretch of speech is used for the whole clip. Pure.
 */
object CaptionLanguages {
    data class Language(val code: String, val label: String)

    val AUTO = Language("", "Auto")

    /** Offered in this order: Auto, the owner's languages first, then others common in the Philippines and Asia. */
    val ALL: List<Language> = listOf(
        AUTO,
        Language("tl", "Filipino"),
        Language("en", "English"),
        Language("es", "Spanish"),
        Language("id", "Indonesian"),
        Language("ms", "Malay"),
        Language("ja", "Japanese"),
        Language("ko", "Korean"),
        Language("zh", "Chinese"),
        Language("hi", "Hindi"),
        Language("ar", "Arabic"),
        Language("vi", "Vietnamese"),
        Language("th", "Thai"),
    )

    fun byCode(code: String?): Language = ALL.firstOrNull { it.code == code.orEmpty() } ?: AUTO

    /** True for a Whisper that knows many languages; English-only Whisper models are named "*.en" by their makers. */
    fun multilingualWhisper(m: AiModelManifest): Boolean =
        m.task == AiTask.SPEECH_TO_TEXT && m.architecture == "whisper" && !whisperEnglishOnly(m)

    fun whisperEnglishOnly(m: AiModelManifest): Boolean =
        m.source.lowercase().contains(".en") || m.files.any { it.path.lowercase().contains(".en-") }

    /**
     * A word for the owner about a big Whisper after import, or null: medium and large run on the phone's processor
     * (sherpa-onnx speech models run on the CPU here), so captions with them take much longer than with tiny or small.
     */
    fun sizeNote(m: AiModelManifest): String? {
        if (m.task != AiTask.SPEECH_TO_TEXT || m.architecture != "whisper") return null
        val name = (m.source + " " + m.files.joinToString(" ") { it.path }).lowercase()
        return when {
            "large" in name || "turbo" in name ->
                "Whisper large is the most accurate but very slow on a phone: captions can take several times as long as the clip, and the phone may get warm. Try it on a short clip first."
            "medium" in name ->
                "Whisper medium is more accurate than small but slow on a phone: captions can take longer than the clip itself. Try it on a short clip first."
            else -> null
        }
    }
}
