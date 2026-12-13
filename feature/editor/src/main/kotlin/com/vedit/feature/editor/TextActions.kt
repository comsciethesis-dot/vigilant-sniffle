package com.vedit.feature.editor

import android.net.Uri
import android.provider.OpenableColumns
import com.vedit.core.model.text.BundledFonts
import com.vedit.core.model.text.ProjectFont
import com.vedit.core.model.text.Srt
import com.vedit.core.model.text.TextPresets
import com.vedit.core.model.text.TextStyle
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.LastingText
import com.vedit.core.model.timeline.TextEdits
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.model.timeline.Track
import com.vedit.core.model.timeline.TrackKind
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.render.text.FontUnavailable
import com.vedit.engine.render.text.TextRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a style change applies to: a text clip's own style, or a subtitle track's style (TXT-09). */
sealed interface StyleTarget {
    data class Clips(val ids: Set<String>) : StyleTarget
    data class SubtitleTrack(val trackId: String) : StyleTarget
}

/** A style not yet committed (a slider moving), drawn live by the preview. */
data class LiveStyle(val target: StyleTarget, val style: TextStyle)

/**
 * The editor's text and subtitle commands (TXT-01..TXT-11). Every change is one pure edit in
 * `:core:model` ([TextEdits]) applied through [EditorViewModel.edit], so each is one undo step.
 */
class TextActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val manifest: ProjectManifest? get() = vm.session?.manifest?.value
    private val timeline: Timeline? get() = manifest?.timeline
    val renderer: TextRenderer get() = TextRenderer.get(vm.context)

    /** The one selected text clip or subtitle cue, or null. */
    fun selected(): Clip? {
        val t = timeline ?: return null
        return view.selection.singleOrNull()?.let { t.clip(it) }?.takeIf { it.isText }
    }

    fun trackOf(clip: Clip): Track? = timeline?.trackOf(clip.id)

    /** Where style changes go for the selection: the cue's track, or the selected text clips. */
    fun styleTarget(): StyleTarget? {
        val clip = selected() ?: return null
        return if (clip.kind == ClipKind.SUBTITLE) trackOf(clip)?.let { StyleTarget.SubtitleTrack(it.id) } else StyleTarget.Clips(setOf(clip.id))
    }

    /** The style the preview shows for the selection now (with a slider's live value). */
    fun style(): TextStyle? {
        val target = styleTarget() ?: return null
        vm.liveStyle.value?.takeIf { it.target == target }?.let { return it.style }
        val clip = selected() ?: return null
        return when (target) {
            is StyleTarget.SubtitleTrack -> trackOf(clip)?.textStyle ?: TextStyle.SUBTITLE_DEFAULT
            is StyleTarget.Clips -> clip.textStyle ?: TextStyle()
        }
    }

    // ---- Adding and editing -------------------------------------------------------------------------

    /** TXT-01: "Text" at the playhead, 3 s, centred, on a text track above the video; opens the text field. */
    fun addText() {
        if (vm.edit { t, fm -> TextEdits.addText(t, fm, view.playheadUs) }) openSheet(keyboard = true)
    }

    /** TXT-14: the selected text clip shown for the whole video, or back to normal timed text. */
    fun setLasting(on: Boolean) {
        val clip = selected()?.takeIf { it.kind == ClipKind.TEXT } ?: return
        if (vm.edit { t, fm -> LastingText.setLasting(t, fm, clip.id, on) }) {
            vm.showInfo(if (on) "This text now shows for the whole video." else "This text is normal timed text again.")
        }
    }

    fun setText(text: String) {
        val clip = selected() ?: return
        if (text != clip.text) vm.edit { t, _ -> TextEdits.setText(t, clip.id, text) }
    }

    /** Opens the text sheet (M3 Part B2) at [tab] (or the last one), with the keyboard up if [keyboard]. */
    fun openSheet(tab: TextTab? = null, keyboard: Boolean = false) =
        vm.updateView { it.copy(clipLevel = ClipLevel.TEXT_EDIT, textTab = tab ?: it.textTab, textKeyboard = keyboard) }

    /** Closes the text sheet; the typed text becomes one undo step. */
    fun closeSheet() {
        commitText()
        vm.updateView { it.copy(clipLevel = null, textKeyboard = false) }
    }

    fun openTab(tab: TextTab) = vm.updateView { it.copy(textTab = tab) }

    fun openStyleTab(tab: StyleTab) = vm.updateView { it.copy(styleTab = tab) }

    /** Typing: the preview shows [text] on [clipId] at once; [commitText] records it. */
    fun previewText(clipId: String, text: String) {
        vm.liveText.value = clipId to text
    }

    /** The typed text as one undo step. Blank text is not applied: the clip keeps its last text. */
    fun commitText() {
        val (id, text) = vm.liveText.value ?: return
        val clip = timeline?.clip(id)
        if (clip != null && text.isNotBlank() && text != clip.text) vm.edit { t, _ -> TextEdits.setText(t, id, text) }
        vm.liveText.value = null
    }

    /** One undoable style change for the selection. */
    fun changeStyle(change: (TextStyle) -> TextStyle) {
        val target = styleTarget() ?: return
        vm.liveStyle.value = null
        vm.edit { t, _ ->
            when (target) {
                is StyleTarget.Clips -> TextEdits.setStyle(t, target.ids, change)
                is StyleTarget.SubtitleTrack -> TextEdits.setTrackStyle(t, target.trackId, change)
            }
        }
    }

    /** A slider moving: shown live, committed once by [commitStyle]. */
    fun previewStyle(change: (TextStyle) -> TextStyle) {
        val target = styleTarget() ?: return
        val base = style() ?: return
        vm.liveStyle.value = LiveStyle(target, change(base).clamped())
    }

    fun commitStyle() {
        val live = vm.liveStyle.value ?: return
        changeStyle { live.style }
    }

    fun applyPreset(preset: TextStyle) = changeStyle { TextPresets.apply(it, preset) }

    /** The owner's saved looks (Presets tab, "Save current style"). */
    val presets: TextPresetStore by lazy { TextPresetStore(java.io.File(vm.context.filesDir, TextPresetStore.FILE_NAME)) }

    /** Saves the selection's current look as a preset named "My style N". */
    fun saveCurrentStyle() {
        val style = style() ?: return
        vm.launch {
            val name = withContext(Dispatchers.IO) { presets.add(style) }
            if (name != null) vm.showInfo("Saved the style as \"$name\".") else vm.showMessage("The style could not be saved: the app's storage could not be written.")
        }
    }

    fun deletePreset(name: String) {
        vm.launch {
            val ok = withContext(Dispatchers.IO) { presets.delete(name) }
            if (!ok) vm.showMessage("\"$name\" could not be deleted: the app's storage could not be written.")
        }
    }

    fun loadPresets() {
        vm.launch { withContext(Dispatchers.IO) { presets.load() } }
    }

    // ---- Fonts (TXT-02, TXT-15) ---------------------------------------------------------------------

    /** Favourite and recent fonts, shared by every project. */
    val fontLibrary: FontLibraryStore by lazy { FontLibraryStore(java.io.File(vm.context.filesDir, FontLibraryStore.FILE_NAME)) }

    fun loadFontLibrary() {
        vm.launch { withContext(Dispatchers.IO) { fontLibrary.load() } }
    }

    /** Fonts to choose from: the bundled ones, then fonts imported on this phone. */
    fun fontChoices(): List<Pair<String, String>> = fontEntries().map { it.id to it.name }

    /** Imported fonts listed from the app's storage; refreshed after an import, rename or delete. */
    private var importedCache: List<FontEntry>? = null
    val fontsVersion = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** The Fonts tab's fonts with their groups: bundled first (the owner's order), then the imported ones. */
    fun fontEntries(): List<FontEntry> {
        val imported = importedCache ?: renderer.fonts.imported().map { FontEntry(it.id, it.name, null, imported = true) }.also { importedCache = it }
        return BUNDLED_ENTRIES + imported
    }

    private fun fontsChanged() {
        importedCache = null
        fontsVersion.value++
    }

    /** Applies [id] to the selection, keeping every other style setting (one undo step), and records it as recent. */
    fun chooseFont(id: String) {
        recordFont(id)
        changeStyle { it.copy(fontId = id) }
        vm.launch { withContext(Dispatchers.IO) { fontLibrary.used(id) } }
    }

    fun toggleFavorite(id: String) {
        vm.launch {
            val ok = withContext(Dispatchers.IO) { fontLibrary.toggleFavorite(id) }
            if (!ok) vm.showMessage("The favourite fonts could not be saved: the app's storage could not be written.")
        }
    }

    /** Renames an imported font's label; the font file is not changed. */
    fun renameFont(id: String, name: String) {
        vm.launch {
            val ok = withContext(Dispatchers.IO) { try { renderer.fonts.rename(id, name) } catch (e: FontUnavailable) { false } }
            if (ok) {
                fontsChanged()
                val s = vm.session
                if (s != null && s.manifest.value.fonts.any { it.id == id }) {
                    s.update { m -> m.copy(fonts = m.fonts.map { if (it.id == id) it.copy(name = name.trim()) else it }) }
                }
            } else {
                vm.showMessage("The font could not be renamed: the app's storage could not be written.")
            }
        }
    }

    /**
     * Removes an imported font from the app's storage. Projects that use it report it missing (never replaced by
     * another font) until it is imported again.
     */
    fun deleteFont(id: String) {
        vm.launch {
            val name = renderer.fonts.nameOf(id) ?: id
            val ok = withContext(Dispatchers.IO) { renderer.fonts.delete(id).also { if (it) fontLibrary.forget(id) } }
            fontsChanged()
            if (ok) vm.showInfo("Deleted the font \"$name\" from the app.") else vm.showMessage("The font \"$name\" could not be deleted.")
        }
    }

    /** Imported fonts used by the project are listed in its manifest. */
    private fun recordFont(id: String) {
        if (!BundledFonts.isImported(id)) return
        val s = vm.session ?: return
        if (s.manifest.value.fonts.any { it.id == id }) return
        val fonts = renderer.fonts
        val file = fonts.fileOf(id) ?: return
        val font = ProjectFont(id, fonts.nameOf(id) ?: id, "", file.extension)
        s.update { m -> if (m.fonts.any { it.id == id }) m else m.copy(fonts = m.fonts + font) }
    }

    /** Copies a picked TTF/OTF into app storage (in the background) and applies it to the selection (if any). */
    fun importFont(uri: Uri) {
        vm.busy.value = "Importing font…"
        vm.launch {
            val name = displayName(uri) ?: "Imported font"
            val result = withContext(Dispatchers.IO) {
                try {
                    val stream = vm.context.contentResolver.openInputStream(uri) ?: throw FontUnavailable("\"$name\" could not be opened.")
                    Result.success(stream.use { renderer.fonts.import(it, name) })
                } catch (e: FontUnavailable) {
                    Result.failure(e)
                } catch (e: Exception) {
                    Result.failure(FontUnavailable("\"$name\" could not be read: ${e.message ?: e.javaClass.simpleName}"))
                }
            }
            vm.busy.value = null
            result.fold(
                onSuccess = { r ->
                    fontsChanged()
                    val font = r.font
                    if (selected()?.kind == ClipKind.TEXT || styleTarget() != null) chooseFont(font.id) else recordFont(font.id)
                    if (r.duplicate) vm.showInfo("\"${font.name}\" is already in My Fonts, so it was not imported again.")
                    else vm.showInfo("Imported the font \"${font.name}\".")
                },
                onFailure = { vm.showMessage(it.message ?: "The font could not be imported.") },
            )
        }
    }

    // ---- Subtitles (TXT-08..TXT-11) -----------------------------------------------------------------

    fun subtitleTracks(): List<Track> = timeline?.tracks?.filter { it.kind == TrackKind.SUBTITLE }.orEmpty()

    /** A 2 s cue at the playhead on the selected cue's track, or the top subtitle track (made if needed). */
    fun addCue() {
        val track = selected()?.takeIf { it.kind == ClipKind.SUBTITLE }?.let { trackOf(it) } ?: subtitleTracks().firstOrNull()
        vm.edit { t, fm -> TextEdits.addCue(t, fm, track?.id, view.playheadUs, "Subtitle") }
            .also { if (it) openSheet(keyboard = true) }
    }

    fun setTiming(startUs: Long, endUs: Long) {
        val clip = selected() ?: return
        vm.edit { t, fm -> TextEdits.setTiming(t, fm, clip.id, startUs, endUs) }
    }

    fun setSubtitleY(y: Double) {
        val clip = selected()?.takeIf { it.kind == ClipKind.SUBTITLE } ?: return
        val track = trackOf(clip) ?: return
        vm.edit { t, _ -> TextEdits.setSubtitleY(t, track.id, y) }
    }

    /**
     * TXT-10: reads an SRT file. Every malformed entry is reported with its line number and nothing is
     * imported, so no cue is ever silently dropped; overlapping cues go onto extra tracks (TXT-11).
     */
    fun importSrt(uri: Uri) {
        vm.busy.value = "Reading subtitles…"
        vm.launch {
            val name = displayName(uri) ?: "Subtitles"
            val bytes = withContext(Dispatchers.IO) {
                runCatching { vm.context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            vm.busy.value = null
            if (bytes == null) return@launch vm.showMessage("\"$name\" could not be read.")
            val parsed = Srt.parseBytes(bytes)
            if (parsed.problems.isNotEmpty()) {
                val shown = parsed.problems.take(MAX_PROBLEMS).joinToString("\n") { "Line ${it.line}: ${it.message}" }
                val more = if (parsed.problems.size > MAX_PROBLEMS) "\n…and ${parsed.problems.size - MAX_PROBLEMS} more" else ""
                return@launch vm.showMessage("\"$name\" was not imported because some entries are malformed:\n$shown$more")
            }
            if (parsed.cues.isEmpty()) return@launch vm.showMessage("\"$name\" has no subtitles in it.")
            val trackName = name.substringBeforeLast('.').ifBlank { "Subtitles" }
            if (vm.edit { t, fm -> TextEdits.importCues(t, fm, parsed.cues, trackName) }) {
                vm.showInfo("Imported ${parsed.cues.size} subtitles from \"$name\".")
            }
        }
    }

    /** The track to export as SRT: the selected cue's, else the top subtitle track. */
    fun exportTrack(): Track? = selected()?.takeIf { it.kind == ClipKind.SUBTITLE }?.let { trackOf(it) } ?: subtitleTracks().firstOrNull()

    /** TXT-10: writes [trackId]'s cues as SRT (UTF-8, CRLF) to the document the owner created. */
    fun exportSrt(trackId: String, uri: Uri) {
        val t = timeline ?: return
        val text = Srt.write(TextEdits.cuesOf(t, trackId))
        vm.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { vm.context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)); true } ?: false }
                    .getOrElse { false }
            }
            if (ok) vm.showInfo("Saved the subtitles as SRT.") else vm.showMessage("The SRT file could not be written there. Choose another place.")
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        vm.context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private companion object {
        const val MAX_PROBLEMS = 5
    }
}
