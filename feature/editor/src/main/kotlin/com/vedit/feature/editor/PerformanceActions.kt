package com.vedit.feature.editor

import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaType
import com.vedit.core.model.perf.Heat
import com.vedit.core.model.perf.ThermalPolicy
import com.vedit.core.model.proxy.Proxies
import com.vedit.core.model.proxy.ProxyMode
import com.vedit.core.model.proxy.ProxyQuality
import com.vedit.core.model.proxy.ProxyRef
import com.vedit.core.project.ProjectManifest
import com.vedit.engine.export.proxy.ProxyJobs
import com.vedit.engine.export.proxy.ProxyState
import com.vedit.engine.export.proxy.ProxyTask
import com.vedit.engine.media.proxy.ProxyStore
import com.vedit.engine.render.device.ThermalMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Preview performance in the editor (M6 Part A): the preview resolution setting (PRV-07), proxy files (PRV-08) made
 * automatically or from the project menu and handed to the preview, and heat (DEV-06): the preview is capped while
 * the phone is warm, playback stops when it is critical, and the owner is told why.
 */
internal class PerformanceActions(private val vm: EditorViewModel, private val manifests: Flow<ProjectManifest>) {
    private val store = ProxyStore(vm.context)
    private val thermal = ThermalMonitor(vm.context)
    private val settings = vm.settingsRepository.settings

    private val _proxiesOn = MutableStateFlow(true)
    /** Proxies are used and can be made (Settings › Preview › Proxies isn't Off). */
    val proxiesOn: StateFlow<Boolean> = _proxiesOn.asStateFlow()
    private val _proxies = MutableStateFlow<Map<String, ProxyRef>>(emptyMap())
    /** Finished proxies of this project's media, by media id; empty when proxies are off. */
    val proxies: StateFlow<Map<String, ProxyRef>> = _proxies.asStateFlow()
    private val _heat = MutableStateFlow(Heat.NORMAL)
    val heat: StateFlow<Heat> = _heat.asStateFlow()
    /** Proxy making, for the preview's small progress line. */
    val proxyState: StateFlow<ProxyState> = ProxyJobs.state

    fun start() {
        thermal.start()
        store.removePartials()
        vm.launch { settings.map { it.previewResolution }.distinctUntilChanged().collect { vm.playback.setResolution(it) } }
        vm.launch { settings.map { it.proxyMode != ProxyMode.OFF }.distinctUntilChanged().collect { _proxiesOn.value = it } }
        // The finished proxies of the project's media: again whenever media, the setting or a finished proxy changes.
        vm.launch {
            combine(manifests.map { it.media }.distinctUntilChanged(), settings.map { it.proxyMode to it.proxyQuality }.distinctUntilChanged(), ProxyJobs.done) { media, (mode, q), _ ->
                Triple(media, mode, q)
            }.collect { (media, mode, q) ->
                _proxies.value = if (mode == ProxyMode.OFF) emptyMap() else withContext(Dispatchers.IO) { store.findAll(media, q) }
            }
        }
        // Automatic: videos on the timeline that the decoders can't play several of at once get one (PRV-08).
        vm.launch {
            combine(manifests, vm.missing, settings.map { it.proxyMode to it.proxyQuality }.distinctUntilChanged(), vm.playback.budget, vm.playback.budgetReady) { m, miss, (mode, q), budget, ready ->
                // Decided against the device's measured budget only, never the fallback guess.
                if (mode != ProxyMode.AUTOMATIC || !ready) emptyList()
                else usedVideos(m, miss.keys).filter { Proxies.needed(it, q, budget.pixelsPerSecond) }.map { it to q }
            }.distinctUntilChanged().collect { wanted -> if (wanted.isNotEmpty()) request(wanted.map { it.first }, wanted.first().second) }
        }
        vm.launch {
            thermal.reading.map { it.heat }.distinctUntilChanged().collect { h ->
                _heat.value = h
                vm.playback.setHeat(h)
                if (ThermalPolicy.stopsPlayback(h) && vm.playing.value) vm.pause()
                ThermalPolicy.message(h)?.let { vm.showInfo(it) }
            }
        }
        vm.launch {
            ProxyJobs.state.map { it.failures }.distinctUntilChanged().collect { f ->
                if (f.isNotEmpty()) { vm.showMessage(f.joinToString("\n")); ProxyJobs.acknowledge() }
            }
        }
    }

    /** Project menu › Make proxies: every video on the timeline larger than the proxy size, whatever the device. */
    fun makeProxiesNow() {
        vm.launch {
            val m = vm.session?.manifest?.value ?: return@launch
            val q = settings.first().proxyQuality
            val candidates = usedVideos(m, vm.missing.value.keys).filter { Proxies.helps(it, q) }
            if (candidates.isEmpty()) {
                vm.showInfo("No video on the timeline is larger than ${q.label}, so none needs a proxy.")
                return@launch
            }
            val added = request(candidates, q)
            val have = candidates.size - added
            vm.showInfo(
                if (added == 0) "Every video larger than ${q.label} already has a proxy (or is being made)."
                else "Making $added prox${if (added == 1) "y" else "ies"} at ${q.label} in the background" + (if (have > 0) "; $have already ready." else ".") +
                    " The preview uses each one as soon as it is done; exports always use the originals.",
            )
        }
    }

    fun cancelProxies() = ProxyJobs.cancel(vm.context)

    fun close() = thermal.stop()

    private fun request(items: List<MediaItem>, q: ProxyQuality): Int =
        ProxyJobs.request(vm.context, items.map { ProxyTask(it, q, store.fileFor(it, q)) })

    private fun usedVideos(m: ProjectManifest, missing: Set<String>): List<MediaItem> {
        val used = m.timeline.allClips().map { it.second.mediaId }.toSet()
        return m.media.filter { it.type == MediaType.VIDEO && it.id in used && it.id !in missing }
    }
}
const val MAKE_PROXIES = "Make proxies for a smooth preview"
