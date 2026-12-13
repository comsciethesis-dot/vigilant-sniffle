package com.vedit.core.model.ai

import com.vedit.core.model.text.anim.EstimatedWordTiming
import kotlinx.serialization.Serializable

/** A recognised word and when it is spoken, in microseconds of the clip's source media. */
@Serializable
data class SpokenWord(val text: String, val startUs: Long, val endUs: Long)

/** One stretch of speech the recogniser heard (between two pauses), in microseconds of the source media. */
@Serializable
data class RecognizedSegment(
    val startUs: Long,
    val endUs: Long,
    val text: String,
    /** Word times measured by the model; empty when the model gives none (they are then estimated). */
    val words: List<SpokenWord> = emptyList(),
)

/** One caption to put on the timeline: source-media times, its text and its words. */
data class CaptionCue(val startUs: Long, val endUs: Long, val text: String, val words: List<SpokenWord>)

/**
 * From a speech recogniser's output to captions (AI-03). sherpa-onnx returns tokens with start times; tokens are
 * joined into words (a token starting with a space or "▁" starts a word, punctuation joins the word before, each
 * CJK character is a word), and segments are cut into captions short enough to read: at most [MAX_CHARS]
 * characters and [MAX_CUE_US] long, preferably after punctuation. Pure.
 */
object SpeechText {
    const val MAX_CHARS = 42
    const val MAX_CUE_US = 5_000_000L
    /** A word is never shown for less than this. */
    const val MIN_WORD_US = 80_000L

    /**
     * Words from [tokens] starting at [startsSec] (seconds from the segment's start, as sherpa-onnx gives them), for
     * a segment from [segStartUs] to [segEndUs]. Each word ends where the next begins (or at the segment's end).
     * Empty when the model gave no times.
     */
    fun words(tokens: List<String>, startsSec: List<Float>, segStartUs: Long, segEndUs: Long): List<SpokenWord> {
        if (tokens.isEmpty() || startsSec.size != tokens.size) return emptyList()
        data class Acc(val text: StringBuilder, val startUs: Long)
        val acc = ArrayList<Acc>()
        for (i in tokens.indices) {
            val raw = tokens[i]
            if (raw.startsWith("<|") || raw.startsWith("<") && raw.endsWith(">")) continue
            val t = (segStartUs + (startsSec[i] * 1_000_000.0).toLong()).coerceIn(segStartUs, segEndUs)
            val startsWord = raw.startsWith(" ") || raw.startsWith("▁") || isCjk(raw.trim().firstOrNull())
            val clean = raw.replace("▁", " ").trim()
            if (clean.isEmpty()) continue
            if (acc.isEmpty() || (startsWord && !isPunctuation(clean)) || isCjk(acc.last().text.lastOrNull())) {
                if (acc.isNotEmpty() && isPunctuation(clean)) acc.last().text.append(clean) else acc += Acc(StringBuilder(clean), t)
            } else {
                acc.last().text.append(clean)
            }
        }
        return acc.mapIndexed { i, a ->
            val end = if (i < acc.lastIndex) acc[i + 1].startUs else segEndUs
            SpokenWord(a.text.toString(), a.startUs, maxOf(end, a.startUs + MIN_WORD_US).coerceAtMost(maxOf(segEndUs, a.startUs + MIN_WORD_US)))
        }
    }

    /** Captions from [segments], in source time. A segment without measured words gets estimated ones. */
    fun cues(segments: List<RecognizedSegment>): List<CaptionCue> = segments.flatMap { seg ->
        val text = seg.text.trim()
        if (text.isEmpty()) return@flatMap emptyList()
        val words = seg.words.ifEmpty { estimate(text, seg.startUs, seg.endUs) }
        split(words, seg.endUs)
    }

    /** Words of [text] spread over [startUs]..[endUs] by their letters ([EstimatedWordTiming]). */
    fun estimate(text: String, startUs: Long, endUs: Long): List<SpokenWord> {
        val parts = if (text.any { isCjk(it) } && ' ' !in text.trim()) text.trim().map { it.toString() } else text.trim().split(Regex("\\s+"))
        val times = EstimatedWordTiming.timings(parts.map { w -> w.count { it.isLetterOrDigit() }.coerceAtLeast(1) }, endUs - startUs)
        return parts.zip(times) { w, t -> SpokenWord(w, startUs + t.startUs, startUs + t.endUs) }
    }

    private fun split(words: List<SpokenWord>, segEndUs: Long): List<CaptionCue> {
        val out = ArrayList<CaptionCue>()
        var cur = ArrayList<SpokenWord>()
        fun textOf(ws: List<SpokenWord>) = joinWords(ws.map { it.text })
        fun flush() {
            if (cur.isEmpty()) return
            out += CaptionCue(cur.first().startUs, cur.last().endUs, textOf(cur), cur.toList())
            cur = ArrayList()
        }
        for (w in words) {
            if (cur.isNotEmpty()) {
                val longer = textOf(cur + w).length > MAX_CHARS || w.endUs - cur.first().startUs > MAX_CUE_US
                // After punctuation, start a new caption once this one is half full.
                val pause = cur.last().text.last() in ".?!。？！" && textOf(cur).length >= MAX_CHARS / 2
                if (longer || pause) flush()
            }
            cur += w
        }
        flush()
        // The last caption of a segment stays up until the segment ends.
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(endUs = maxOf(out.last().endUs, segEndUs))
        return out
    }

    /** A word (or one CJK character) said this many times in a row or more is the recogniser looping. */
    const val MAX_REPEATS = 3
    private val TAG_SPANS = Regex("""\[[^\]]*]|\([^)]*\)|\*[^*]*\*|♪+|\[[^\]]*$|\([^)]*$""")

    /**
     * Text a recogniser gave, without what is not speech: Whisper writes sound tags such as "[Music]", "(music)" or
     * "*sad*" for music and noise, and can get stuck repeating one word or character ("kong kong kong …"). Tags are
     * removed (an unclosed one up to the end) and a run of the same word is cut to one. Empty when nothing is left.
     */
    fun cleanRecognized(text: String): String {
        val untagged = TAG_SPANS.replace(text, " ")
        val words = untagged.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map(::collapseCharRun)
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            var j = i + 1
            while (j < words.size && key(words[j]) == key(words[i])) j++
            // Two in a row is often real ("araw araw"); three or more is the model looping, kept once.
            if (j - i >= MAX_REPEATS) out += words[i] else out.addAll(words.subList(i, j))
            i = j
        }
        return out.joinToString(" ").takeIf { t -> t.any { it.isLetterOrDigit() } } ?: ""
    }

    private fun key(w: String) = w.trimEnd(',', '.', '!', '?').lowercase()

    /** A CJK character repeated [MAX_REPEATS] times or more in one word ("黏黏黏黏") becomes one. */
    private fun collapseCharRun(w: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < w.length) {
            var j = i + 1
            while (j < w.length && w[j] == w[i]) j++
            if (j - i >= MAX_REPEATS && isCjk(w[i])) sb.append(w[i]) else sb.append(w, i, j)
            i = j
        }
        return sb.toString()
    }

    /** Words joined with spaces, except around CJK characters. */
    fun joinWords(words: List<String>): String {
        val sb = StringBuilder()
        for (w in words) {
            if (sb.isNotEmpty() && !(isCjk(sb.last()) || isCjk(w.firstOrNull()))) sb.append(' ')
            sb.append(w)
        }
        return sb.toString()
    }

    private fun isPunctuation(s: String) = s.all { !it.isLetterOrDigit() }

    fun isCjk(c: Char?): Boolean {
        if (c == null) return false
        val b = Character.UnicodeBlock.of(c)
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS || b == Character.UnicodeBlock.HIRAGANA || b == Character.UnicodeBlock.KATAKANA ||
            b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
    }
}
