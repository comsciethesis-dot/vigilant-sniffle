package com.vedit.feature.editor

import com.vedit.core.model.text.anim.AnimPreset
import com.vedit.core.model.text.anim.AnimTab
import com.vedit.core.model.text.anim.TextAnimation
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.TextAnimEdits
import com.vedit.engine.render.text.AnimTilePreviews
import com.vedit.engine.render.text.AnimTileSource
import androidx.lifecycle.viewModelScope
import com.vedit.core.model.timeline.EditResult
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The text panel's Animations tab (TXT-07). A text clip has its own animations; a subtitle cue shows its
 * track's, which apply to every cue on the track. Every change is one pure edit ([TextAnimEdits]) through
 * [EditorViewModel.edit], so each is one undo step. Bookmarks are app settings, shared by all projects.
 */
class AnimationActions internal constructor(private val vm: EditorViewModel) {
    /** Where the tiles' moving previews come from; tests may put a stand-in here. */
    internal var tiles: AnimTileSource? = null
    fun tileSource(): AnimTileSource = tiles ?: AnimTilePreviews.get(vm.context).also { tiles = it }

    /**
     * Plays a range once in the preview, then calls back. The real player follows the audio clock, which
     * Robolectric tests don't have, so they put a recorder here.
     */
    internal var player: (fromUs: Long, untilUs: Long, onEnd: () -> Unit) -> Unit = { from, until, onEnd ->
        vm.playback.play(from, until, onEnd) { us -> vm.updateView { it.copy(playheadUs = us, stepping = false) } }
    }

    /** The range [playOnce] last played, for tests. */
    internal var lastPlayed: Pair<Long, Long>? = null
        private set

    /** Bookmarked preset ids, oldest first. */
    val bookmarks: StateFlow<List<String>> by lazy {
        vm.settingsRepository.settings.map { it.animationBookmarks }.stateIn(vm.viewModelScope, SharingStarted.Eagerly, emptyList())
    }

    private fun selected(): Clip? = vm.text.selected()

    /** The animations shown for the selection (None everywhere when it has none). */
    fun current(): TextAnimation {
        val clip = selected() ?: return TextAnimation()
        val a = if (clip.kind == ClipKind.SUBTITLE) vm.text.trackOf(clip)?.animation else clip.animation
        return a ?: TextAnimation()
    }

    /** Length of the selected text or cue, which In plus Out may not exceed. */
    fun clipUs(): Long = selected()?.let { it.endUs - it.startUs } ?: 0L

    private fun change(op: (TextAnimation) -> TextAnimation): Boolean {
        val clip = selected() ?: return false
        return vm.edit { t, _ ->
            if (clip.kind == ClipKind.SUBTITLE) {
                val track = t.trackOf(clip.id) ?: return@edit EditResult.Rejected("That subtitle track no longer exists.")
                TextAnimEdits.setForTrack(t, track.id, op)
            } else {
                TextAnimEdits.setForClips(t, listOf(clip.id), op)
            }
        }
    }

    /**
     * Applies [preset] (None when null) to [tab] and plays it once on the real text in the preview. In
     * and Out keep their length within the text's, so In plus Out never exceeds it.
     */
    fun choose(tab: AnimTab, preset: AnimPreset?) {
        val clipUs = clipUs()
        val ok = change { a ->
            var next = a.with(tab, preset?.id)
            if (preset != null && tab == AnimTab.IN) next = next.withIn(next.inUs, clipUs)
            if (preset != null && tab == AnimTab.OUT) next = next.withOut(next.outUs, clipUs)
            next
        }
        if (ok && preset != null) playOnce(tab)
    }

    /** In and Out lengths from the duration bar, as one undo step when the finger lifts. */
    fun setDurations(inUs: Long, outUs: Long) {
        val clipUs = clipUs()
        change { a -> a.withIn(inUs, clipUs).withOut(outUs, clipUs).withIn(inUs, clipUs) }
    }

    fun setSpeed(speed: Double) {
        change { it.copy(loopSpeed = speed.coerceIn(TextAnimation.MIN_SPEED, TextAnimation.MAX_SPEED)) }
    }

    fun setHighlight(argb: Long) {
        change { it.copy(highlightColor = argb or 0xFF000000) }
    }

    fun toggleBookmark(preset: AnimPreset) {
        vm.launch {
            vm.settingsRepository.toggleAnimationBookmark(preset.id)
            val on = preset.id in vm.settingsRepository.current().animationBookmarks
            vm.showInfo(if (on) "Bookmarked \"${preset.name}\"." else "Removed \"${preset.name}\" from bookmarks.")
        }
    }

    /**
     * Plays the part of the selected text where [tab]'s animation shows (the In from the start, the Out up
     * to the end, Loop and Captions across the whole text), then puts the playhead back where it was.
     */
    fun playOnce(tab: AnimTab) {
        val clip = selected() ?: return
        val (inUs, outUs) = current().effectiveDurations(clip.endUs - clip.startUs)
        val (from, until) = when (tab) {
            AnimTab.IN -> clip.startUs to clip.startUs + inUs
            AnimTab.OUT -> clip.endUs - outUs to clip.endUs
            else -> clip.startUs to clip.endUs
        }
        val back = vm.view.value.playheadUs
        lastPlayed = from to until
        vm.pause()
        player(from, until) { vm.setPlayhead(back) }
    }
}
