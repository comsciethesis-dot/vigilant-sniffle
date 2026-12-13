package com.vedit.core.model.ai

/**
 * A file found in what the owner picked: its path inside the import (`/`-separated), its size and, for a `.tflite`
 * file, what its metadata says it is ([VisionModels.sniff]).
 */
data class ImportedFile(val path: String, val bytes: Long, val kind: TfliteKind? = null)

/** What [ModelDetector] made of an import. */
sealed interface Detection {
    /**
     * A model this app can run: [roles] maps each kept file to its role (a role such as [ModelRoles.LEXICON] or
     * [ModelRoles.DATA] may appear on several files); everything else in the import is [dropped].
     */
    data class Found(
        val task: AiTask,
        val architecture: String,
        val roles: List<Pair<String, String>>,
        val dropped: List<String>,
    ) : Detection {
        fun path(role: String): String? = roles.firstOrNull { it.first == role }?.second
    }

    /** Not a model this app can run, with the reason in words for the owner. */
    data class NotRecognised(val reason: String) : Detection
}

/**
 * Works out which model an import holds from its file names (AI-01). sherpa-onnx models come as folders of
 * `.onnx` files and a `tokens.txt`, usually in a `.tar.bz2` named after the model, so the archive's name is part of
 * the evidence. Test recordings, scripts and read-me files are left out; where an archive holds the same file in
 * two precisions, [ModelPrecision] decides which is kept. Pure; the AI engine's test load is the real check.
 */
object ModelDetector {

    private val JUNK_EXTENSIONS = setOf("wav", "mp3", "flac", "py", "sh", "md", "txt.orig", "jpg", "png", "gif", "pdf", "ipynb", "log", "json.orig")
    private val JUNK_NAMES = setOf("readme", "license", "licence", "notice", ".ds_store", "thumbs.db", "config.yaml", "export-onnx.py")

    fun detect(files: List<ImportedFile>, sourceName: String, precision: ModelPrecision): Detection {
        val usable = files.filter { !isJunk(it.path) }
        val onnx = usable.filter { ext(it.path) == "onnx" }
        val hay = (listOf(sourceName) + usable.map { it.path }).joinToString("\n").lowercase()
        if (onnx.isEmpty()) {
            val tflite = usable.filter { ext(it.path) == "tflite" }
            if (tflite.isNotEmpty()) return VisionModels.detect(files, tflite, sourceName)
            return Detection.NotRecognised(
                when {
                    usable.any { ext(it.path) == "task" } -> "This is a MediaPipe .task bundle. Import the model's .tflite file instead (MediaPipe's model pages offer it)."
                    usable.isEmpty() -> "Nothing usable was found in what you picked (only recordings, scripts or read-me files)."
                    else -> "No .onnx model file was found in what you picked. Speech models are imported as their sherpa-onnx archive (.tar.bz2) or as all their files together."
                },
            )
        }
        val pick = Picker(onnx, precision)
        val tokens = usable.filter { base(it.path).endsWith("tokens.txt") }.minByOrNull { it.path.length }?.path

        // Voice activity and noise reduction: one file, named after the model.
        pick.single { "silero" in it && "vad" in it }?.let { return found(files, AiTask.VOICE_ACTIVITY, "silero", listOf(ModelRoles.MODEL to it)) }
        pick.single { "ten-vad" in it || "ten_vad" in it }?.let { return found(files, AiTask.VOICE_ACTIVITY, "ten", listOf(ModelRoles.MODEL to it)) }
        pick.single { "gtcrn" in it }?.let { return found(files, AiTask.SPEECH_ENHANCEMENT, "gtcrn", listOf(ModelRoles.MODEL to it)) }
        pick.single { "dpdfnet" in it }?.let { return found(files, AiTask.SPEECH_ENHANCEMENT, "dpdfnet", listOf(ModelRoles.MODEL to it)) }

        if ("streaming" in hay || onnx.any { "chunk-" in base(it.path) }) {
            return Detection.NotRecognised(
                "This is a streaming (live) speech model. Captions need a non-streaming one, for example a sherpa-onnx Whisper, SenseVoice or offline Zipformer model.",
            )
        }

        // Text to speech.
        val voices = usable.firstOrNull { base(it.path) == "voices.bin" }?.path
        if (voices != null) {
            val model = pick.single { true } ?: return ambiguous(onnx)
            if (tokens == null) return missing("tokens.txt", "text-to-speech")
            val arch = if ("kitten" in hay) "kitten" else "kokoro"
            return found(files, AiTask.TEXT_TO_SPEECH, arch, listOf(ModelRoles.MODEL to model, ModelRoles.VOICES to voices, ModelRoles.TOKENS to tokens) + lexicons(usable) + data(usable))
        }
        if ("matcha" in hay) return Detection.NotRecognised("Matcha text-to-speech models need a separate vocoder file and are not supported. Use a Piper (VITS), Kokoro or Kitten model.")
        if ("vits" in hay || "piper" in hay) {
            val model = pick.single { true } ?: return ambiguous(onnx)
            if (tokens == null) return missing("tokens.txt", "text-to-speech")
            return found(files, AiTask.TEXT_TO_SPEECH, "vits", listOf(ModelRoles.MODEL to model, ModelRoles.TOKENS to tokens) + lexicons(usable) + data(usable))
        }

        // Speech to text.
        if ("whisper" in hay) {
            val enc = pick.one { "encoder" in it } ?: return missing("encoder .onnx", "Whisper")
            val dec = pick.one { "decoder" in it } ?: return missing("decoder .onnx", "Whisper")
            if (tokens == null) return missing("tokens.txt", "Whisper")
            // Whisper large and turbo keep their full-precision weights in a "<name>.weights" file beside the .onnx.
            val weights = listOf(enc, dec).mapNotNull { o -> usable.firstOrNull { it.path == o.removeSuffix(".onnx") + ".weights" }?.path }
            return found(files, AiTask.SPEECH_TO_TEXT, "whisper", listOf(ModelRoles.ENCODER to enc, ModelRoles.DECODER to dec, ModelRoles.TOKENS to tokens) + weights.map { ModelRoles.DATA to it })
        }
        if ("moonshine" in hay) {
            if (tokens == null) return missing("tokens.txt", "Moonshine")
            val pre = pick.one { "preprocess" in it }
            return if (pre != null) {
                val enc = pick.one { "encode" in it && "uncached" !in it && "cached" !in it } ?: return missing("encode .onnx", "Moonshine")
                val unc = pick.one { "uncached_decode" in it || "uncached-decode" in it } ?: return missing("uncached_decode .onnx", "Moonshine")
                val cac = pick.one { ("cached_decode" in it || "cached-decode" in it) && "uncached" !in it } ?: return missing("cached_decode .onnx", "Moonshine")
                found(files, AiTask.SPEECH_TO_TEXT, "moonshine", listOf(ModelRoles.PREPROCESSOR to pre, ModelRoles.ENCODER to enc, ModelRoles.UNCACHED_DECODER to unc, ModelRoles.CACHED_DECODER to cac, ModelRoles.TOKENS to tokens))
            } else {
                val enc = pick.one { "encode" in it } ?: return missing("encoder .onnx", "Moonshine")
                val merged = pick.one { "merged" in it } ?: return missing("merged decoder .onnx", "Moonshine")
                found(files, AiTask.SPEECH_TO_TEXT, "moonshine", listOf(ModelRoles.ENCODER to enc, ModelRoles.MERGED_DECODER to merged, ModelRoles.TOKENS to tokens))
            }
        }
        val enc = pick.one { "encoder" in it }
        val dec = pick.one { "decoder" in it }
        val join = pick.one { "joiner" in it }
        if (enc != null && dec != null && join != null) {
            if (tokens == null) return missing("tokens.txt", "transducer")
            return found(files, AiTask.SPEECH_TO_TEXT, "transducer", listOf(ModelRoles.ENCODER to enc, ModelRoles.DECODER to dec, ModelRoles.JOINER to join, ModelRoles.TOKENS to tokens) + data(usable))
        }
        val ctcArch = when {
            "sense-voice" in hay || "sense_voice" in hay || "sensevoice" in hay -> "sense_voice"
            "paraformer" in hay -> "paraformer"
            "nemo" in hay || "citrinet" in hay || "parakeet" in hay -> "nemo_ctc"
            "zipformer" in hay && "ctc" in hay -> "zipformer_ctc"
            "wenet" in hay -> "wenet_ctc"
            else -> null
        }
        if (ctcArch != null) {
            val model = pick.single { true } ?: return ambiguous(onnx)
            if (tokens == null) return missing("tokens.txt", "speech-to-text")
            return found(files, AiTask.SPEECH_TO_TEXT, ctcArch, listOf(ModelRoles.MODEL to model, ModelRoles.TOKENS to tokens))
        }
        return Detection.NotRecognised(
            "The files (${onnx.joinToString { base(it.path) }}) don't match a model this app knows. Supported: Silero or TEN voice activity, " +
                "GTCRN or DPDFNet noise reduction, Whisper, Moonshine, SenseVoice, Paraformer, NeMo CTC, Zipformer (offline transducer or CTC) " +
                "speech to text, and Piper (VITS), Kokoro or Kitten text to speech. Keep the archive's own name: it tells the app which model it is.",
        )
    }

    /** A readable name for a model from the file(s) the owner picked: the archive's name without its extensions. */
    fun displayName(sourceName: String): String {
        var n = sourceName.substringAfterLast('/').trim()
        for (suffix in listOf(".tar.bz2", ".tar.gz", ".tgz", ".tar.xz", ".tar", ".zip", ".onnx", ".tflite", ".task")) {
            if (n.lowercase().endsWith(suffix)) { n = n.dropLast(suffix.length); break }
        }
        n = n.removePrefix("sherpa-onnx-").ifBlank { "Model" }
        return n.take(80)
    }

    private class Picker(val onnx: List<ImportedFile>, val precision: ModelPrecision) {
        /** The best file whose lower-case base name matches, preferring the precision asked for. */
        fun one(match: (String) -> Boolean): String? = best(onnx.filter { match(base(it.path).lowercase()) })

        /** Like [one], but only when every .onnx file is the same model in two precisions or fewer. */
        fun single(match: (String) -> Boolean): String? {
            val hits = onnx.filter { match(base(it.path).lowercase()) }
            if (hits.isEmpty()) return null
            val stems = hits.map { stem(base(it.path).lowercase()) }.toSet()
            return if (stems.size == 1) best(hits) else null
        }

        private fun best(hits: List<ImportedFile>): String? {
            if (hits.isEmpty()) return null
            val (small, full) = hits.partition { isInt8(it.path) }
            val ordered = when (precision) {
                ModelPrecision.SMALLER -> small.ifEmpty { full }
                ModelPrecision.ACCURATE -> full.ifEmpty { small }
            }
            // Shortest name first: "encoder.onnx" over "encoder-epoch-99-avg-1.onnx" copies is arbitrary, but stable.
            return ordered.minWith(compareBy({ it.path.length }, { it.path })).path
        }
    }

    private fun found(all: List<ImportedFile>, task: AiTask, arch: String, roles: List<Pair<String, String>>): Detection.Found {
        val kept = roles.distinctBy { it.second }
        val keptPaths = kept.map { it.second }.toSet()
        return Detection.Found(task, arch, kept, all.map { it.path }.filter { it !in keptPaths }.sorted())
    }

    private fun lexicons(files: List<ImportedFile>): List<Pair<String, String>> =
        files.filter { base(it.path).lowercase().let { n -> n.startsWith("lexicon") && n.endsWith(".txt") } }.sortedBy { it.path }.map { ModelRoles.LEXICON to it.path }

    /** Text normalisation rules and dictionaries the runtime reads from the model's folder. */
    private fun data(files: List<ImportedFile>): List<Pair<String, String>> =
        files.filter { f ->
            val p = f.path.lowercase()
            ext(p) == "fst" || ext(p) == "far" || "/dict/" in "/$p" || base(p) == "bpe.vocab" || base(p) == "bpe.model"
        }.sortedBy { it.path }.map { ModelRoles.DATA to it.path }

    private fun missing(what: String, family: String) = Detection.NotRecognised("This looks like a $family model, but its $what is missing. Import the whole archive, or pick all its files together.")

    private fun ambiguous(onnx: List<ImportedFile>) =
        Detection.NotRecognised("There are several different .onnx files (${onnx.joinToString { base(it.path) }}), so the app can't tell which one is the model. Import one model at a time.")

    fun isJunk(path: String): Boolean {
        val p = path.lowercase()
        val name = base(p)
        if (p.startsWith("__macosx/") || "/__macosx/" in p || name.startsWith("._")) return true
        if ("test_wavs/" in p || "test-wavs/" in p || "/test_data/" in "/$p") return true
        if (name in JUNK_NAMES || name.startsWith("readme") || name.startsWith("license")) return true
        // espeak-ng phoneme data is no longer read by sherpa-onnx 2.x (its config marks dataDir as ignored).
        if ("espeak-ng-data/" in p) return true
        return ext(name) in JUNK_EXTENSIONS
    }

    private fun base(path: String) = path.substringAfterLast('/')
    private fun ext(path: String) = base(path).substringAfterLast('.', "").lowercase()
    private fun isInt8(path: String) = ".int8." in base(path).lowercase() || "-int8" in base(path).lowercase() || "_int8" in base(path).lowercase()

    /** The name without precision marks and extension, to tell "the same model in two precisions" apart. */
    private fun stem(name: String) = name.removeSuffix(".onnx").replace(".int8", "").replace("-int8", "").replace("_int8", "").replace(".fp16", "").replace("-fp16", "")
}
