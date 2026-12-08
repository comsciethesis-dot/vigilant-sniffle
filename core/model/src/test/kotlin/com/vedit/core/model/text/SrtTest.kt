package com.vedit.core.model.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-10: SRT parse and write, round trip, BOM, CRLF, multi-line, overlapping and malformed cues. */
class SrtTest {
    private val sample = "1\n00:00:01,000 --> 00:00:02,500\nHello\n\n2\n00:00:03,000 --> 00:00:04,000\nTwo lines\nof text\n"

    @Test fun parsesCuesWithMultipleLines() {
        val r = Srt.parse(sample)
        assertEquals(emptyList<SrtProblem>(), r.problems)
        assertEquals(listOf(SrtCue(1000, 2500, "Hello"), SrtCue(3000, 4000, "Two lines\nof text")), r.cues)
    }

    @Test fun crlfAndCrLineEndsAndABomGiveTheSameCues() {
        val expected = Srt.parse(sample).cues
        assertEquals(expected, Srt.parse("﻿" + sample.replace("\n", "\r\n")).cues)
        assertEquals(expected, Srt.parse(sample.replace("\n", "\r")).cues)
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.replace("\n", "\r\n").toByteArray(Charsets.UTF_8)
        assertEquals(expected, Srt.parseBytes(bomBytes).cues)
        assertEquals(expected, Srt.parseBytes(sample.toByteArray(Charsets.UTF_8)).cues)
    }

    @Test fun writeThenParseIsTheSame() {
        val cues = listOf(SrtCue(0, 999, "Start"), SrtCue(61_234, 3_723_456, "Über naïve 😀\nsecond line"), SrtCue(5000, 6000, "Overlap A"), SrtCue(5500, 7000, "Overlap B"))
        val text = Srt.write(cues)
        assertTrue(text.contains("01:02:03,456"))
        assertTrue("CRLF line ends", text.contains("\r\n") && !text.replace("\r\n", "").contains("\n"))
        val back = Srt.parseBytes(text.toByteArray(Charsets.UTF_8))
        assertEquals(emptyList<SrtProblem>(), back.problems)
        assertEquals(cues.sortedBy { it.startMs }, back.cues)
        assertEquals(text, Srt.write(back.cues))
    }

    @Test fun overlappingCuesAreKept() {
        val r = Srt.parse("1\n00:00:01,000 --> 00:00:05,000\nA\n\n2\n00:00:02,000 --> 00:00:03,000\nB\n")
        assertEquals(2, r.cues.size)
        assertTrue(r.problems.isEmpty())
    }

    @Test fun malformedEntriesAreReportedWithTheirLineNumbersAndTheRestKept() {
        val text = listOf(
            "1", "00:00:01,000 --> 00:00:02,000", "Good one", "", // lines 1-4
            "2", "00:00:03,000 -> 00:00:04,000", "Bad arrow", "", // line 6 bad timing
            "x", "00:00:05,000 --> 00:00:06,000", "Bad number", "", // line 9 bad number
            "4", "00:00:08,000 --> 00:00:07,000", "Backwards", "", // line 14 ends before start
            "5", "00:00:09,000 --> 00:00:10,000", "", // line 17: no text (blank ends the block)
            "6", "00:00:11,000 --> 00:00:12,000", "Last good",
        ).joinToString("\n")
        val r = Srt.parse(text)
        assertEquals(listOf("Good one", "Last good"), r.cues.map { it.text })
        assertEquals(listOf(6, 9, 14, 17), r.problems.map { it.line })
        assertTrue(r.problems[0].message, r.problems[0].message.contains("-> 00:00:04,000"))
    }

    @Test fun cueWithoutNumberAndDotMillisecondsIsAccepted() {
        val r = Srt.parse("00:00:01.5 --> 00:00:02.250\nNo number\n")
        assertEquals(listOf(SrtCue(1500, 2250, "No number")), r.cues)
    }

    @Test fun notUtf8IsReportedNotGuessed() {
        val r = Srt.parseBytes(byteArrayOf('1'.code.toByte(), 0x0A, 0xFF.toByte(), 0xFE.toByte(), 0x0A))
        assertTrue(r.cues.isEmpty())
        assertEquals(1, r.problems.size)
        assertTrue(r.problems[0].message.contains("UTF-8"))
    }
}
