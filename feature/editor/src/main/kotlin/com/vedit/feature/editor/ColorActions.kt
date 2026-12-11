package com.vedit.feature.editor

import android.net.Uri
import android.provider.OpenableColumns
import com.vedit.core.model.color.ColorDefs
import com.vedit.core.model.color.ColorKeys
import com.vedit.core.model.color.LutFormatException
import com.vedit.core.model.timeline.Clip
import com.vedit.core.model.timeline.ClipKind
import com.vedit.core.model.timeline.ColorEdits
import com.vedit.core.model.timeline.EffectEdits
import com.vedit.core.project.color.LutEntry
import com.vedit.core.project.color.LutStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

const val FILTERS_TOOL = "Filters"
const val ADJUST_TOOL = "Adjust"
const val CHROMA_TOOL = "Chroma key"

/** The tabs of the colour panel (COL-01..COL-07), CapCut's order: Filters first, then Adjust and the finer tools. */
enum class ColorTab(val label: String) { FILTERS("Filters"), ADJUST("Adjust"), HSL("HSL"), CURVES("Curves"), WHEELS("Wheels"), LUT("LUT") }

/**
 * The editor's colour tools (COL-01..COL-07, KF-05 colour, PRV-09, VID-11). Adjust and Chroma key are effect clips, so the
 * settings, the live ruler drag, keyframes and presets go through [EffectActions]; this adds what is colour-only: adding
 * them from the toolbar or a clip, the colour panel's tab, filters, LUT import and the before/after view.
 */
class ColorActions internal constructor(private val vm: EditorViewModel) {
    private val view get() = vm.view.value
    private val timeline get() = vm.session?.manifest?.value?.timeline

    /** The LUT library (COL-06), shared by every project. */
    val luts: LutStore by lazy { LutStore(lutDir(vm.context)).also { it.load() } }

    /** Before/after (PRV-09): while held, the preview draws the timeline without its Adjust clips. Never exported. */
    private val _comparing = MutableStateFlow(false)
    val comparing: StateFlow<Boolean> = _comparing

    /** The one selected Adjust clip, or null. */
    fun selectedAdjust(): Clip? = vm.effects.selectedEffect()?.takeIf { ColorDefs.isColor(it.videoEffect?.effectId) }

    /** The one selected Chroma key clip, or null. */
    fun selectedChroma(): Clip? = vm.effects.selectedEffect()?.takeIf { ColorDefs.isChroma(it.videoEffect?.effectId) }

    private fun selectedPicture(): Clip? =
        view.selection.singleOrNull()?.let { timeline?.clip(it) }?.takeIf { it.kind == ClipKind.VIDEO || it.kind == ClipKind.IMAGE }

    /**
     * The main toolbar's Filters and Adjust: an Adjust clip at the playhead over all layers below (CapCut's adjustment layer),
     * with the colour panel open on [tab].
     */
    fun addAdjust(tab: ColorTab) {
        val at = view.playheadUs
        vm.pause()
        if (vm.edit { t, fm -> EffectEdits.add(t, fm, at, ColorDefs.ADJUST_ID) }) open(tab)
    }

    /** A picture clip's Filters, Adjust or Chroma key: its own colour clip (reused if it already has one), then its panel. */
    fun openOnClip(toolId: String, tab: ColorTab = ColorTab.ADJUST) {
        val clip = selectedPicture() ?: return vm.showMessage("Select a video or photo clip first.")
        vm.pause()
        if (!vm.edit { t, _ -> ColorEdits.openOnClip(t, clip.id, toolId) }) return
        if (ColorDefs.isChroma(toolId)) vm.effects.open(EffectPanel.ADJUST) else open(tab)
    }

    /** Opens the colour panel on [tab] for the selected Adjust clip. */
    fun open(tab: ColorTab = view.colorTab) {
        if (selectedAdjust() == null) return vm.showMessage(ColorEdits.NOT_ADJUST)
        vm.pause()
        vm.updateView { it.copy(effectPanel = EffectPanel.COLOR, colorTab = tab, clipLevel = null, toolLevel = ToolLevel.MAIN) }
    }

    fun showTab(tab: ColorTab) = vm.updateView { it.copy(colorTab = tab) }

    fun close() {
        _comparing.value = false
        vm.effects.close()
    }

    /** Filters (COL-07): built-in filter [index] (0 = none) at full strength, at the playhead. */
    fun setFilter(index: Int) {
        val clip = selectedAdjust() ?: return vm.showMessage(ColorEdits.NOT_ADJUST)
        val at = view.playheadUs
        vm.effects.live.value = null
        vm.edit { t, fm -> ColorEdits.setFilter(t, fm, clip.id, at, index) }
    }

    /** The open tab's Reset: its settings back to their defaults at the playhead (the LUT tab also removes the LUT). */
    fun resetTab(tab: ColorTab) {
        val clip = selectedAdjust() ?: return
        val at = view.playheadUs
        if (tab == ColorTab.LUT) vm.edit { t, _ -> ColorEdits.setLut(t, clip.id, null) }
        vm.edit { t, fm -> ColorEdits.resetAt(t, fm, clip.id, at, keysOf(tab)) }
    }

    /** Before/after (PRV-09): held down shows the picture without grading; released shows it graded again. */
    fun compare(on: Boolean) {
        if (on) vm.pause()
        _comparing.value = on
    }

    // ---- LUTs (COL-06) ----------------------------------------------------------------------------

    fun lutName(id: String?): String? = id?.let { luts.byId(it)?.name ?: "Missing LUT" }

    /** Reads a `.cube` file the owner picked (never changing it), keeps a checked copy in the library and uses it. */
    fun importLut(uri: Uri) {
        val clip = selectedAdjust() ?: return vm.showMessage(ColorEdits.NOT_ADJUST)
        vm.busy.value = "Reading LUT…"
        vm.launch {
            val name = displayName(uri) ?: "LUT.cube"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = vm.context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException("the file could not be opened")
                    if (bytes.size > MAX_LUT_BYTES) throw LutFormatException("The file is ${bytes.size / 1_000_000} MB; LUTs up to ${MAX_LUT_BYTES / 1_000_000} MB can be used.")
                    luts.import(name, bytes.toString(Charsets.UTF_8))
                }
            }
            vm.busy.value = null
            result.fold(
                onSuccess = { entry -> useLut(clip.id, entry); vm.showInfo("Imported \"${entry.name}\".") },
                onFailure = { e -> vm.showMessage("\"$name\" was not imported. ${LutStore.reasonOf(e)}") },
            )
        }
    }

    /** Uses library LUT [entry] on the selected Adjust clip. */
    fun useLut(entry: LutEntry) {
        val clip = selectedAdjust() ?: return vm.showMessage(ColorEdits.NOT_ADJUST)
        useLut(clip.id, entry)
    }

    private fun useLut(clipId: String, entry: LutEntry) {
        vm.edit { t, _ -> ColorEdits.setLut(t, clipId, entry.id) }
    }

    fun removeLut() {
        val clip = selectedAdjust() ?: return
        vm.edit { t, _ -> ColorEdits.setLut(t, clip.id, null) }
    }

    /** Saves the selected Adjust clip's settings and LUT as a preset (COL-07, "My presets"). */
    fun savePreset() {
        val clip = selectedAdjust() ?: return vm.showMessage(ColorEdits.NOT_ADJUST)
        val values = vm.effects.values()
        val lut = clip.videoEffect?.lutId
        vm.launch {
            val name = vm.transitions.presets.addEffect(ColorDefs.ADJUST_ID, values, lut)
            if (name == null) vm.showMessage("The preset could not be saved: app storage could not be written.")
            else vm.showInfo("Saved \"$name\". It is under Filters › Mine.")
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        vm.context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    companion object {
        /** A 65-point LUT is about 7 MB of text; more is not a LUT. */
        const val MAX_LUT_BYTES = 20_000_000

        fun lutDir(context: android.content.Context): File = File(context.filesDir, LutStore.DIR)

        /** The settings each tab's Reset puts back. */
        fun keysOf(tab: ColorTab): List<String> = when (tab) {
            ColorTab.FILTERS -> listOf(ColorKeys.PRESET_KEY, ColorKeys.PRESET_AMOUNT)
            ColorTab.ADJUST -> ColorKeys.BASIC + ColorKeys.TONE
            ColorTab.HSL -> com.vedit.core.model.color.HueBand.entries.flatMap { listOf(ColorKeys.hue(it), ColorKeys.sat(it), ColorKeys.light(it)) }
            ColorTab.CURVES -> com.vedit.core.model.color.CurveChannel.entries.flatMap { c ->
                (0 until ColorKeys.CURVE_POINTS).flatMap { i -> listOfNotNull(ColorKeys.curveY(c, i), ColorKeys.curveX(c, i).takeIf { i in 1 until ColorKeys.CURVE_POINTS - 1 }) }
            }
            ColorTab.WHEELS -> com.vedit.core.model.color.Wheel.entries.flatMap { listOf(ColorKeys.wheelX(it), ColorKeys.wheelY(it), ColorKeys.wheelLuma(it)) }
            ColorTab.LUT -> listOf(ColorKeys.LUT_AMOUNT)
        }
    }
}
