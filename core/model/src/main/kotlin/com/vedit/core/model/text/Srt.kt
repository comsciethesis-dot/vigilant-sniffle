package com.vedit.core.model.text

/** One SubRip cue (TXT-10): times in milliseconds, text with "\n" between lines. */
data class SrtCue(val startMs: Long, val endMs: Long, val text: String)

/** A malformed SRT entry, with the line (1-based) where it starts. Reported to the owner, never dropped silently. */
data class SrtProblem(val line: Int, val message: String)

data class SrtParse(val cues: List<SrtCue>, val problems: List<SrtProblem>)

/**
 * SubRip (.srt) reading and writing (TXT-10). Reads UTF-8 with or without a byte-order mark, CRLF, CR or
 * LF line ends, multi-line cues, a missing cue number, "." as well as "," before the milliseconds, and
 * overlapping cues (kept as they are). Each malformed entry is skipped and listed in
 * [SrtParse.problems] with its line number. Pure, unit-tested.
 */
object Srt {
    private val TIMING = Regex("""^\s*(\d{1,3}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})\s*-->\s*(\d{1,3}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})(\s.*)?$""")

    /** Decodes [bytes] as UTF-8 (a BOM is skipped); invalid UTF-8 is reported, not guessed at. */
    fun parseBytes(bytes: ByteArray): SrtParse {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            return SrtParse(emptyList(), listOf(SrtProblem(1, "The file is not UTF-8 text. Save it as UTF-8 and import it again.")))
        }
        return parse(text)
    }

    fun parse(content: String): SrtParse {
        val text = content.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.split('\n')
        val cues = ArrayList<SrtCue>()
        val problems = ArrayList<SrtProblem>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].isBlank()) { i++; continue }
            val blockStart = i
            var j = i
            while (j < lines.size && lines[j].isNotBlank()) j++
            val block = lines.subList(i, j)
            i = j
            var k = 0
            if (TIMING.matchEntire(block[0]) == null) {
                if (block[0].trim().toLongOrNull() == null) {
                    problems += SrtProblem(blockStart + 1, "Expected a cue number or a time line like 00:00:01,000 --> 00:00:02,000, found \"${block[0].trim().take(40)}\".")
                    continue
                }
                k = 1
            }
            if (k >= block.size) {
                problems += SrtProblem(blockStart + 1, "Cue ${block[0].trim()} has no time line.")
                continue
            }
            val m = TIMING.matchEntire(block[k])
            if (m == null) {
                problems += SrtProblem(blockStart + k + 1, "The time line \"${block[k].trim().take(60)}\" is not in the form 00:00:01,000 --> 00:00:02,000.")
                continue
            }
            val g = m.groupValues
            val start = ms(g[1], g[2], g[3], g[4])
            val end = ms(g[5], g[6], g[7], g[8])
            if (start == null || end == null) {
                problems += SrtProblem(blockStart + k + 1, "The time line \"${block[k].trim()}\" has minutes or seconds above 59.")
                continue
            }
            if (end <= start) {
                problems += SrtProblem(blockStart + k + 1, "The cue ends (${format(end)}) before or when it starts (${format(start)}).")
                continue
            }
            val body = block.drop(k + 1).joinToString("\n") { it.trimEnd() }
            if (body.isBlank()) {
                problems += SrtProblem(blockStart + 1, "The cue at ${format(start)} has no text.")
                continue
            }
            cues += SrtCue(start, end, body)
        }
        return SrtParse(cues, problems)
    }

    /** SubRip text of [cues] in order of start, numbered from 1, CRLF line ends, UTF-8 without a BOM when encoded. */
    fun write(cues: List<SrtCue>): String = buildString {
        cues.sortedWith(compareBy({ it.startMs }, { it.endMs })).forEachIndexed { n, c ->
            append(n + 1).append("\r\n")
            append(format(c.startMs)).append(" --> ").append(format(c.endMs)).append("\r\n")
            append(c.text.replace("\r\n", "\n").split('\n').joinToString("\r\n")).append("\r\n\r\n")
        }
    }

    /** 00:01:02,345 for 62 345 ms. */
    fun format(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms / 60_000 % 60
        val s = ms / 1000 % 60
        val f = ms % 1000
        return "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, h, m, s, f)
    }

    private fun ms(h: String, m: String, s: String, f: String): Long? {
        val mm = m.toLong()
        val ss = s.toLong()
        if (mm > 59 || ss > 59) return null
        // "5" after the comma means 500 ms only in sloppy files; SRT always has three digits, so pad on the right.
        val frac = f.padEnd(3, '0').toLong()
        return h.toLong() * 3_600_000 + mm * 60_000 + ss * 1000 + frac
    }
}
