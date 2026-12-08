package com.vedit.core.model.timeline

import com.vedit.core.model.text.SrtCue
import com.vedit.core.model.text.TextStyle
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT-01, TXT-03, TXT-08..TXT-11: text clips, cue timing, SRT import into tracks, style serialisation. */
class TextEditsTest {
    @Test fun textGoesOnATextTrackAboveTheVideoAtThePlayheadForThreeSeconds() {
        val t = TextEdits.addText(sampleTimeline(), fm25, f(30)).applied()
        val tl = t.timeline.valid()
        assertEquals(TrackKind.TEXT, tl.tracks.first().kind)
        val clip = tl.clip(t.selection!!.single())!!
        assertEquals(ClipKind.TEXT, clip.kind)
        assertEquals(f(30), clip.startUs)
        assertEquals(f(30 + 75), clip.endUs)
        assertEquals("Text", clip.text)
        // A second text at an overlapping time goes on a second text track, on top.
        val two = TextEdits.addText(tl, fm25, f(40), "Two").ok().valid()
        assertEquals(listOf(TrackKind.TEXT, TrackKind.TEXT), two.tracks.take(2).map { it.kind })
        assertEquals("Two", two.tracks[0].clips.single().text)
        // A new video track still goes under the text tracks.
        val withVideo = TrackEdits.add(two, TrackKind.VIDEO).ok().valid()
        assertEquals(TrackKind.VIDEO, withVideo.tracks[2].kind)
    }

    @Test fun textClipsMoveTrimSplitAndDeleteLikeOtherClips() {
        var t = TextEdits.addText(Timeline(), fm25, f(0)).ok()
        val id = t.tracks[0].clips[0].id
        t = ClipEdits.move(t, fm25, listOf(id), id, f(10)).ok().valid()
        assertEquals(f(10), t.clip(id)!!.startUs)
        t = ClipEdits.split(t, fm25, f(40), listOf(id)).ok().valid()
        assertEquals(2, t.tracks[0].clips.size)
        assertTrue(t.tracks[0].clips.all { it.text == "Text" && it.textStyle != null })
        t = ClipEdits.delete(t, listOf(id)).ok().valid()
        assertEquals(1, t.tracks[0].clips.size)
    }

    @Test fun retypingAndRestylingAreEditsAndBlankTextIsRefused() {
        var t = TextEdits.addText(Timeline(), fm25, 0).ok()
        val id = t.tracks[0].clips[0].id
        t = TextEdits.setText(t, id, "Hello 😀\nworld").ok()
        assertEquals("Hello 😀\nworld", t.clip(id)!!.text)
        assertTrue(TextEdits.setText(t, id, "  ").refusal().contains("Type some text"))
        t = TextEdits.setStyle(t, listOf(id)) { it.copy(size = 9999.0, bold = true) }.ok()
        assertEquals(TextStyle.MAX_SIZE, t.clip(id)!!.textStyle!!.size, 0.0)
        assertTrue(t.clip(id)!!.textStyle!!.bold)
    }

    @Test fun cueTimingIsSnappedAndCannotOverlapOrBeEmpty() {
        var t = TextEdits.importCues(Timeline(), fm25, listOf(SrtCue(1000, 2000, "A"), SrtCue(3000, 4000, "B")), "Subs").ok().valid()
        val (a, b) = t.tracks[0].clips
        t = TextEdits.setTiming(t, fm25, a.id, 1_010_000, 2_490_000).ok().valid()
        assertEquals(f(25), t.clip(a.id)!!.startUs)
        assertEquals(f(62), t.clip(a.id)!!.endUs) // 2.49 s → nearest frame 62.25 → 62
        assertTrue(TextEdits.setTiming(t, fm25, a.id, 1_000_000, 3_500_000).refusal().contains("overlaps"))
        assertTrue(TextEdits.setTiming(t, fm25, b.id, 3_000_000, 3_000_000).refusal().contains("one frame"))
        t = TextEdits.setText(t, b.id, "B edited").ok()
        assertEquals("B edited", t.clip(b.id)!!.text)
    }

    @Test fun overlappingImportedCuesGoOnAnotherSubtitleTrackNoneAreLost() {
        val cues = listOf(SrtCue(0, 4000, "Long"), SrtCue(1000, 2000, "Inside"), SrtCue(5000, 6000, "After"))
        val t = TextEdits.importCues(sampleTimeline(), fm25, cues, "film.srt").ok().valid()
        val subs = t.tracksOf(TrackKind.SUBTITLE)
        assertEquals(listOf("film.srt", "film.srt (2)"), subs.map { it.name })
        assertEquals(listOf("Long", "After"), subs[0].clips.map { it.text })
        assertEquals(listOf("Inside"), subs[1].clips.map { it.text })
        assertEquals(TextStyle.SUBTITLE_DEFAULT, subs[0].textStyle)
        // Export gives back the same times (25 fps frames are whole milliseconds).
        assertEquals(listOf(SrtCue(0, 4000, "Long"), SrtCue(5000, 6000, "After")), TextEdits.cuesOf(t, subs[0].id))
    }

    @Test fun addCueFillsUpToTheNextCueAndRefusesOnTopOfOne() {
        var t = TextEdits.importCues(Timeline(), fm25, listOf(SrtCue(3000, 4000, "B")), "S").ok()
        val track = t.tracks[0].id
        t = TextEdits.addCue(t, fm25, track, f(50), "New").ok().valid()
        val cue = t.tracks[0].clips.first()
        assertEquals(f(50) to f(75), cue.startUs to cue.endUs) // stops at the next cue (3 s)
        assertTrue(TextEdits.addCue(t, fm25, track, f(60), "X").refusal().contains("already a cue"))
        // With no track, a new subtitle track is made.
        assertEquals(2, TextEdits.addCue(t, fm25, null, 0, "Y").ok().valid().tracksOf(TrackKind.SUBTITLE).size)
    }

    @Test fun trackStyleAndPlacementApplyToTheWholeSubtitleTrack() {
        var t = TextEdits.importCues(Timeline(), fm25, listOf(SrtCue(0, 1000, "A")), "S").ok()
        val id = t.tracks[0].id
        t = TextEdits.setTrackStyle(t, id) { it.copy(color = 0xFFFFFF00, box = false) }.ok()
        assertEquals(0xFFFFFF00, t.tracks[0].textStyle!!.color)
        t = TextEdits.setSubtitleY(t, id, 0.9).ok()
        assertEquals(0.5, t.tracks[0].subtitleY, 0.0)
        assertTrue(TextEdits.setStyle(t, listOf(t.tracks[0].clips[0].id)) { it }.refusal().contains("text clip"))
    }

    @Test fun textStyleAndTextClipsSurviveSerialisation() {
        val style = TextStyle(fontId = "u-0123456789abcdef", size = 55.5, bold = true, italic = true, color = 0xFF112233, align = com.vedit.core.model.text.TextAlign.RIGHT,
            letterSpacing = 0.1, lineSpacing = 1.4, strokeColor = 0xFF445566, strokeWidth = 0.08, shadow = true, shadowColor = 0x80000000, shadowBlur = 0.2,
            shadowOffset = 0.1, box = true, boxColor = 0xFF778899, boxOpacity = 0.4, boxRadius = 0.5)
        val t = TextEdits.addText(Timeline(), fm25, 0, "Line 1\nLine 2 😀", style).ok()
        val json = Json { encodeDefaults = true }
        val back = json.decodeFromString(Timeline.serializer(), json.encodeToString(Timeline.serializer(), t))
        assertEquals(t, back)
        assertEquals(style, back.tracks[0].clips[0].textStyle)
        // Old clips without the new fields read with null text.
        val old = Json { ignoreUnknownKeys = true }.decodeFromString(Clip.serializer(), """{"id":"c1","mediaId":"m","kind":"VIDEO","startUs":0,"endUs":40000}""")
        assertNull(old.text)
    }
}
