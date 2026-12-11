package com.vedit.feature.editor

import com.vedit.feature.media.MediaLibrary
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val COPY_MEDIA = "Copy media into project"
const val STOP_COPYING = "Stop copying media"

/** Where copying media into the project is (MED-16): file [index] of [total], [fraction] of that file. */
data class MediaCopyProgress(val index: Int, val total: Int, val fraction: Double, val name: String)

/**
 * The project menu's "Copy media into project" (MED-16): copies every readable picked file into the project's own
 * folder, so the project keeps working when the originals are moved or deleted. The originals are only read. Progress
 * shows over the preview; the menu item turns into Stop while it runs. Copying stops when the editor closes.
 */
internal class MediaCopyActions(private val vm: EditorViewModel, private val library: MediaLibrary) {
    private val _progress = MutableStateFlow<MediaCopyProgress?>(null)
    val progress: StateFlow<MediaCopyProgress?> = _progress.asStateFlow()
    @Volatile private var cancelled = false
    private var job: Job? = null


    fun start() {
        val session = vm.session ?: return
        if (job?.isActive == true) return
        cancelled = false
        _progress.value = MediaCopyProgress(0, 0, 0.0, "")
        job = vm.launchJob {
            val result = library.copyIntoProject(session, vm.missing.value.keys, { i, n, f, name -> _progress.value = MediaCopyProgress(i, n, f, name) }) { cancelled }
            _progress.value = null
            result.fold(
                onSuccess = { n ->
                    vm.showInfo(
                        when {
                            cancelled -> "Copying stopped. $n file${if (n == 1) "" else "s"} copied before that stay in the project."
                            n == 0 -> "Every file is already in the project."
                            else -> "Copied $n file${if (n == 1) "" else "s"} into the project. The originals were not changed."
                        },
                    )
                },
                onFailure = { vm.showMessage(it.message ?: "The media could not be copied.") },
            )
        }
    }

    fun stop() { cancelled = true }
}
