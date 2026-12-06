package com.vedit.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vedit.core.data.AppInfo
import com.vedit.core.model.VLog
import com.vedit.engine.media.device.DeviceCapabilities
import com.vedit.engine.media.device.DeviceCapabilitiesProbe
import com.vedit.engine.media.device.DeviceReport
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface CapabilitiesState {
    data object Loading : CapabilitiesState
    data class Ready(val caps: DeviceCapabilities, val report: String) : CapabilitiesState
    data class Failed(val message: String) : CapabilitiesState
}

/** Device capabilities (DEV-01) and their text report (DEV-02). */
@HiltViewModel
class DeviceCapabilitiesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appInfo: AppInfo,
) : ViewModel() {
    private val _state = MutableStateFlow<CapabilitiesState>(CapabilitiesState.Loading)
    val state: StateFlow<CapabilitiesState> = _state.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refresh()
    }

    fun refresh() = viewModelScope.launch {
        _state.value = CapabilitiesState.Loading
        _state.value = try {
            val caps = withContext(Dispatchers.Default) { DeviceCapabilitiesProbe(context).probe() }
            CapabilitiesState.Ready(caps, DeviceReport.format(caps, "${appInfo.versionName} (${appInfo.versionCode}, ${appInfo.buildType})"))
        } catch (e: Exception) {
            VLog.e(TAG, "Capability probe failed", e)
            CapabilitiesState.Failed("Reading device capabilities failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun export(target: Uri) = viewModelScope.launch {
        val ready = _state.value as? CapabilitiesState.Ready ?: return@launch
        _message.value = try {
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(target, "wt") ?: error("The chosen location cannot be written.")
                out.use { it.write(ready.report.toByteArray()) }
            }
            "Report saved. Bring this file to the next development session."
        } catch (e: Exception) {
            VLog.e(TAG, "Report export failed", e)
            "Saving the report failed: ${e.message}"
        }
    }

    fun dismissMessage() { _message.value = null }

    private companion object {
        const val TAG = "DeviceCaps"
    }
}
