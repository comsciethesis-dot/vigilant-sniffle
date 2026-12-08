package com.vedit.feature.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Android's system photo picker for videos and photos, several at once, numbered in the order the owner
 * taps them (owner decision 2026-12-08, DECISIONS.md). No permission is needed; the links it returns are
 * by media id, so they survive renames, and they can be kept with a persistable grant.
 */
class PickVideosAndPhotos : ActivityResultContracts.PickMultipleVisualMedia() {
    override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
        super.createIntent(context, input).putExtra(MediaStore.EXTRA_PICK_IMAGES_IN_ORDER, true)

    companion object {
        val REQUEST: PickVisualMediaRequest = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
    }
}

/**
 * Audio through the Storage Access Framework (audio has no system picker), opening in the Audio section
 * of the files app (the media provider's audio root) with only audio files offered.
 */
class PickAudioFiles : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, AUDIO_ROOT)

    companion object {
        val TYPES: Array<String> = arrayOf("audio/*")
        val AUDIO_ROOT: Uri = DocumentsContract.buildRootUri("com.android.providers.media.documents", "audio_root")
    }
}
