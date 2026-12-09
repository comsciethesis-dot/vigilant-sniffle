package com.vedit.core.model.timeline

import com.vedit.core.model.audio.ChannelMode
import com.vedit.core.model.keyframe.KeyValues
import com.vedit.core.model.keyframe.Keyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AUD-03, AUD-04, AUD-05, AUD-06, KF-04, TL-05: sound edits on the timeline model. */
class AudioEditsTest {
    private val t0 = sampleTimeline()
    private val video = t0.clipsOn("Video 1").first()
    private val sound = t0.clipsOn("Audio 1").first()
    private val songClip = t0.clipsOn("Audio 2").first()

    @Test fun aVideoClipEditsItsLinkedSound() {
        assertEquals(listOf(sound.id), AudioEdits.soundClips(t0, listOf(video.id)).map { it.id })
        val t = AudioEdits.setVolume(t0, fm25, listOf(video.id), f(10), 2.0).ok()
        assertEquals(2.0, t.clip(sound.id)!!.volume, 0.0)
        assertEquals(1.0, t.clip(video.id)!!.volume, 0.0)
        // A silent video has no sound to change.
        val silent = t0.clipsOn("Video 1")[1]
        assertEquals(AudioEdits.NO_SOUND, AudioEdits.setVolume(t0, fm25, listOf(silent.id), f(300), 0.5).refusal())
    }

    @Test fun volumeIsKeptIn0To1000Percent() {
        assertEquals(10.0, AudioEdits.setVolume(t0, fm25, listOf(songClip.id), f(120), 25.0).ok().clip(songClip.id)!!.volume, 0.0)
        assertEquals(0.0, AudioEdits.setVolume(t0, fm25, listOf(songClip.id), f(120), -2.0).ok().clip(songClip.id)!!.volume, 0.0)
    }

    @Test fun everyVolumeInputWritesIntoTheKeyframeAtThePlayhead() {
        // A keyframe at clip frame 0 (100%) and one at frame 75 (3 s at 25 fps).
        var t = KeyframeEdits.add(t0, fm25, songClip.id, songClip.startUs).ok()
        val at = songClip.startUs + f(75)
        // The ruler, a typed value and Reset all set a volume at the playhead: each lands in the keyframe there.
        for ((input, value) in listOf("ruler" to 0.0, "typed" to 0.4, "reset" to 1.0)) {
            t = AudioEdits.setVolume(t, fm25, listOf(songClip.id), at, value).ok()
            val c = t.clip(songClip.id)!!
            assertEquals(input, 2, c.keyframes.size)
            assertEquals(input, value, c.keyframes.last().values.volume, 0.0)
            assertEquals(input, value, c.volumeAt(at), 0.0)
            assertEquals(input, 1.0, c.keyframes.first().values.volume, 0.0)
        }
        // Half a frame off still goes into the same keyframe (the M3 Part C2 rule).
        t = AudioEdits.setVolume(t, fm25, listOf(songClip.id), at + 19_000, 0.3).ok()
        assertEquals(2, t.clip(songClip.id)!!.keyframes.size)
        assertEquals(0.3, t.clip(songClip.id)!!.keyframes.last().values.volume, 0.0)
        // Through the video: its linked sound gets the keyframe.
        var v = KeyframeEdits.add(t0, fm25, sound.id, f(0)).ok()
        v = AudioEdits.setVolume(v, fm25, listOf(video.id), f(50), 0.0).ok()
        assertEquals(listOf(1.0, 0.0), v.clip(sound.id)!!.keyframes.map { it.values.volume })
        assertEquals(0.0, v.clip(sound.id)!!.gainAt(f(50)), 0.0)
        assertEquals(0.0, v.clip(sound.id)!!.gainAt(f(100)), 0.0)
    }

    @Test fun theDiamondAddsAVolumeKeyframeWithTheVolumeThereAndRemovingTheLastKeepsIt() {
        var t = AudioEdits.setVolume(t0, fm25, listOf(songClip.id), f(120), 0.5).ok()
        t = KeyframeEdits.toggle(t, fm25, songClip.id, f(120)).ok()
        val kf = t.clip(songClip.id)!!.keyframes.single()
        assertEquals(0.5, kf.values.volume, 0.0)
        t = AudioEdits.setVolume(t, fm25, listOf(songClip.id), f(200), 2.0).ok()
        t = KeyframeEdits.toggle(t, fm25, songClip.id, f(200)).ok() // removes the 200% one
        t = KeyframeEdits.toggle(t, fm25, songClip.id, f(120)).ok() // removes the last one
        val c = t.clip(songClip.id)!!
        assertTrue(c.keyframes.isEmpty())
        assertEquals(0.5, c.volume, 0.0)
        // Outside the clip with keyframes: refused with the reason.
        val k = KeyframeEdits.toggle(t, fm25, songClip.id, f(120)).ok()
        assertEquals(KeyframeEdits.OUTSIDE_ANIMATED_SOUND, AudioEdits.setVolume(k, fm25, listOf(songClip.id), f(10), 0.2).refusal())
    }

    @Test fun fadesAreFrameAlignedLimitedToHalfAndUndoableAsOneEdit() {
        val t = AudioEdits.setFades(t0, fm25, listOf(songClip.id), fadeInUs = 1_010_000, fadeOutUs = 999_000_000).ok()
        val c = t.clip(songClip.id)!!
        assertEquals(f(25), c.fadeInUs)
        assertEquals(c.durationUs / 2, c.fadeOutUs)
        // Leaving one out keeps it.
        val t2 = AudioEdits.setFades(t, fm25, listOf(songClip.id), fadeOutUs = f(10)).ok()
        assertEquals(f(25), t2.clip(songClip.id)!!.fadeInUs)
        assertEquals(f(10), t2.clip(songClip.id)!!.fadeOutUs)
    }

    @Test fun splittingKeepsTheFadeInOnTheFirstHalfAndTheFadeOutOnTheSecond() {
        val t = AudioEdits.setFades(t0, fm25, listOf(songClip.id), fadeInUs = f(25), fadeOutUs = f(50)).ok()
        val s = ClipEdits.split(t, fm25, f(300), listOf(songClip.id)).ok().valid()
        val (left, right) = s.clipsOn("Audio 2")
        assertEquals(f(25), left.fadeInUs); assertEquals(0L, left.fadeOutUs)
        assertEquals(0L, right.fadeInUs); assertEquals(f(50), right.fadeOutUs)
        // Trimming keeps the fades, acting on at most half of what is left.
        val trimmed = TrimEdits.trim(s, fm25, right.id, ClipEdge.TAIL, f(320)).ok()
        val r = trimmed.clip(right.id)!!
        assertEquals(f(50), r.fadeOutUs)
        assertEquals(f(10), r.fadeOutHeardUs)
    }

    @Test fun channelsAreSetOnTheSound() {
        val t = AudioEdits.setChannels(t0, listOf(video.id), ChannelMode.LEFT).ok()
        assertEquals(ChannelMode.LEFT, t.clip(sound.id)!!.channels)
        assertEquals(ChannelMode.STEREO, t.clip(songClip.id)!!.channels)
    }

    @Test fun extractAudioCreatesAnAlignedClipBelowTheVideoAndMutesTheOriginal() {
        val withLook = AudioEdits.setFades(AudioEdits.setVolume(t0, fm25, listOf(video.id), 0, 0.8).ok(), fm25, listOf(video.id), fadeInUs = f(10)).ok()
        val r = AudioEdits.extract(withLook, video.id, hasSound = true).applied()
        val t = r.timeline.valid()
        val id = r.selection!!.single()
        val e = t.clip(id)!!
        assertEquals(video.startUs, e.startUs)
        assertEquals(video.endUs, e.endUs)
        assertEquals(video.sourceInUs, e.sourceInUs)
        assertEquals(video.mediaId, e.mediaId)
        assertNull(e.linkId)
        assertEquals(0.8, e.volume, 0.0)
        assertEquals(f(10), e.fadeInUs)
        // Directly below the video tracks: a new audio track at the top of the audio tracks (Audio 1 held the sound there).
        val firstAudio = t.tracks.first { it.kind == TrackKind.AUDIO }
        assertEquals(id, firstAudio.clips.single().id)
        assertEquals(t.tracks.indexOfLast { it.kind.isVisual } + 1, t.tracks.indexOf(firstAudio))
        // The video's own sound is muted and stays linked to it.
        val own = t.clip(sound.id)!!
        assertEquals(0.0, own.volume, 0.0)
        assertEquals(video.linkId, own.linkId)
        assertEquals(0.0, own.gainAt(f(100)), 0.0)
        // Refusals.
        assertEquals("This video has no sound this phone can play.", AudioEdits.extract(t0, video.id, hasSound = false).refusal())
        assertNotEquals("", AudioEdits.extract(t0, sound.id, hasSound = true).refusal())
    }

    @Test fun extractAtAFractionalRateStaysOnTheVideosFrames() {
        val t = Timeline().add(videoWithSound("v1", 7), 0, fmNtsc)
        val v = t.tracks.first().clips.first()
        val split = ClipEdits.split(t, fmNtsc, fmNtsc.timeOf(91), listOf(v.id)).ok()
        val second = split.tracks.first().clips[1]
        val r = AudioEdits.extract(split, second.id, true).applied()
        val e = r.timeline.clip(r.selection!!.single())!!
        assertEquals(second.startUs, e.startUs)
        assertEquals(second.endUs, e.endUs)
        assertEquals(second.sourceInUs, e.sourceInUs)
        r.timeline.valid(fmNtsc)
    }

    @Test fun soloAndMuteFlags() {
        val audio2 = t0.named("Audio 2")
        val t = TrackEdits.setSolo(t0, audio2.id, true).ok()
        assertTrue(t.track(audio2.id)!!.solo)
        assertEquals("Only audio tracks can be soloed.", TrackEdits.setSolo(t0, t0.named("Video 1").id, true).refusal())
        // The main track's speaker mutes the video track's clip sound.
        val m = TrackEdits.setMuted(t0, t0.named("Video 1").id, true).ok()
        assertTrue(m.named("Video 1").muted)
    }

    @Test fun volumeKeyframesSurviveSplit() {
        val c = songClip.copy(keyframes = listOf(Keyframe(0, KeyValues(volume = 1.0)), Keyframe(f(100), KeyValues(volume = 0.0))))
        val t = t0.copy(tracks = t0.tracks.map { tr -> tr.copy(clips = tr.clips.map { if (it.id == c.id) c else it }) })
        val before = t.clip(c.id)!!.gainAt(f(150))
        val s = ClipEdits.split(t, fm25, f(150), listOf(c.id)).ok()
        val right = s.clipsOn("Audio 2")[1]
        assertEquals(before, right.gainAt(f(150)), 1e-12)
        assertEquals(0.0, right.gainAt(f(200)), 0.0)
    }
}
