package com.vedit.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.vedit.ai.runtime.AiClient
import androidx.room.Room
import com.vedit.core.data.ProjectRepository
import com.vedit.core.data.EffectRequests
import com.vedit.core.data.ProjectSessionManager
import com.vedit.core.data.db.VeditDatabase
import com.vedit.core.data.settings.SettingsRepository
import com.vedit.core.model.Fingerprint
import com.vedit.core.model.FrameMath
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.ProjectSettings
import com.vedit.core.model.timeline.ClipPlacement
import com.vedit.core.model.timeline.EditResult
import com.vedit.core.model.timeline.MarkerEdits
import com.vedit.core.model.timeline.MediaSource
import com.vedit.core.model.timeline.Timeline
import com.vedit.core.project.BackupManager
import com.vedit.core.project.ProjectStore
import com.vedit.core.project.SessionMarkers
import com.vedit.core.project.VeditArchive
import com.vedit.engine.media.timeline.TimelineAssetCache
import com.vedit.feature.media.MediaLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.UUID

/** The editor's real dependencies over a temporary folder and an in-memory index, as in production. */
class EditorTestGraph(private val context: Context) {
    val root: File = File(context.filesDir, "editor-${UUID.randomUUID()}").apply { mkdirs() }
    private val store = ProjectStore(File(root, "app"))
    private val db = Room.inMemoryDatabaseBuilder(context, VeditDatabase::class.java).build()
    val repo = ProjectRepository(store, BackupManager(store), VeditArchive(store), db.projectDao(), Dispatchers.IO)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(PreferenceDataStoreFactory.create { File(root, "settings.preferences_pb") })
    val manager = ProjectSessionManager(repo, settings, SessionMarkers(File(root, "app")), appScope)
    private val library = MediaLibrary(context, repo, Dispatchers.IO)
    private val assets = TimelineAssetCache(context, appScope)
    /** Effects Studio's hand-over to the editor (UI-07). */
    val effectRequests = EffectRequests()

    fun viewModel(projectId: String?): EditorViewModel = EditorViewModel(
        SavedStateHandle(if (projectId == null) emptyMap() else mapOf(EditorViewModel.ARG_PROJECT_ID to projectId)),
        context, manager, repo, library, assets, appScope, settings, effectRequests, AiClient(context),
    )

    /**
     * A 30 fps project with a video with sound at 0–8 s (its file exists but is not decodable), a
     * photo at 10–15 s (a real PNG), a song on a second audio track whose file is missing, and a marker.
     */
    fun sampleProject(name: String = "UI test"): String = offMain {
        val m = repo.create(name, ProjectSettings.DEFAULT, null)
        val photoFile = File(root, "photo.png").also { writePng(it) }
        val videoFile = File(root, "clip.mp4").also { it.writeBytes(ByteArray(4096) { i -> (i * 31).toByte() }) }
        val video = item("v1", videoFile, MediaType.VIDEO, 8_000_000, audioCodec = "AAC")
        val photo = item("p1", photoFile, MediaType.IMAGE, null)
        val song = item("s1", File(root, "gone.mp3"), MediaType.AUDIO, 20_000_000)
        val fm = FrameMath(m.settings.frameRate)
        var t = Timeline()
        t = ClipPlacement.addMedia(t, fm, MediaSource("v1", MediaType.VIDEO, 8_000_000, true), 0).ok()
        t = ClipPlacement.addMedia(t, fm, MediaSource("p1", MediaType.IMAGE, null, false), 10_000_000).ok()
        t = ClipPlacement.addMedia(t, fm, MediaSource("s1", MediaType.AUDIO, 20_000_000, false), 0).ok()
        t = MarkerEdits.addMarker(t, fm, 6_000_000, "Chorus").ok()
        repo.save(m.copy(media = listOf(video, photo, song), timeline = t))
        writePng(repo.thumbnailFile(m.id, "p1"))
        m.id
    }

    /**
     * Runs [block] on a background thread while the main looper keeps running, as on a device. Blocking
     * the main thread instead (runBlocking) deadlocks with view-model work that resumes on it.
     */
    fun <T> offMain(block: suspend () -> T): T {
        val job = appScope.async { block() }
        waitFor { job.isCompleted }
        return runBlocking { job.await() }
    }

    fun close() {
        try {
            offMain { manager.close() }
        } finally {
            appScope.cancel()
            db.close()
            root.deleteRecursively()
        }
    }

    private fun item(id: String, file: File, type: MediaType, durationUs: Long?, audioCodec: String? = null) = MediaItem(
        id = id,
        uri = Uri.fromFile(file).toString(),
        displayName = file.name,
        type = type,
        metadata = MediaMetadata(
            container = file.extension.uppercase(), durationUs = durationUs, width = if (type == MediaType.AUDIO) null else 1920,
            height = if (type == MediaType.AUDIO) null else 1080, audioCodec = audioCodec ?: if (type == MediaType.AUDIO) "MP3" else null,
            sizeBytes = 4096,
        ),
        fingerprint = Fingerprint(4096, durationUs, id.padEnd(64, '0'), id.padEnd(64, '1')),
        importedAtMs = 0,
    )

    private fun writePng(target: File) {
        target.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 320f, 180f, Color.rgb(255, 160, 60), Color.rgb(60, 90, 200), Shader.TileMode.CLAMP) }
        Canvas(bmp).drawRect(0f, 0f, 320f, 180f, paint)
        FileOutputStream(target).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

fun EditResult.ok(): Timeline = (this as? EditResult.Applied)?.timeline ?: error("refused: ${(this as EditResult.Rejected).reason}")

/**
 * Runs the main looper (where view models work) until [condition] holds. Robolectric's clock only moves
 * when told to, so it is advanced along with real time; otherwise delayed work (debounces) never runs.
 */
fun waitFor(timeoutMs: Long = 10_000, condition: () -> Boolean) {
    val end = System.currentTimeMillis() + timeoutMs
    val looper = shadowOf(Looper.getMainLooper())
    while (!condition()) {
        check(System.currentTimeMillis() < end) { "condition not met within $timeoutMs ms" }
        looper.idleFor(Duration.ofMillis(10))
        Thread.sleep(10)
    }
}

/**
 * Robolectric's native graphics threads look these classes up through JNI and abort the test process if
 * the JVM has not loaded them yet, so they are loaded first, on a normal thread.
 */
fun preloadClassesForNativeGraphics() {
    listOf("Buffer", "ByteBuffer", "ShortBuffer", "CharBuffer", "IntBuffer", "LongBuffer", "FloatBuffer", "DoubleBuffer")
        .forEach { Class.forName("java.nio.$it") }
}

/** Saves a screenshot of the whole screen to `build/outputs/editor-ui/[name].png` for inspection. */
fun ComposeContentTestRule.capture(name: String) {
    val bitmap = onRoot().captureToImage().asAndroidBitmap()
    val out = File("build/outputs/editor-ui/$name.png")
    out.parentFile?.mkdirs()
    FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
