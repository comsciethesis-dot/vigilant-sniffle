package com.vedit.feature.editor

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vedit.core.ui.VeditTheme
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Diagnostic (temporary, M4 Part B): opening the Volume typing dialog made the test JVM's native memory run away in
 * CI. A thread dump showed the dialog's window relaying out again and again (each relayout makes a new window surface
 * in Robolectric). This opens dialog variants, counts the dialog window's layout passes (stopping a variant after
 * [LIMIT]) and records what changed between them, then fails with the findings so they show in the CI log.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w403dp-h881dp-port-xxhdpi")
class DialogMeasureProbeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class Runaway(msg: String) : RuntimeException(msg)

    private val report = StringBuilder()
    private var history = ArrayList<String>()
    private var layouts = 0
    private var draws = 0
    private var writesSinceLayout = 0
    private val writeStacks = LinkedHashMap<String, Int>()

    private fun rootFields(root: Any?): String = if (root == null) "null" else buildString {
        var c: Class<*>? = root.javaClass
        while (c != null && c != Any::class.java) {
            for (f in c.declaredFields) {
                if (f.name in ROOT_FIELDS) runCatching { f.isAccessible = true; append(f.name).append('=').append(f.get(root)).append(' ') }
            }
            c = c.superclass
        }
    }

    @Composable
    private fun Watch() {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val decor = window?.decorView ?: view.rootView
            var last = ""
            val onLayout = ViewTreeObserver.OnGlobalLayoutListener {
                layouts++
                val a = window?.attributes
                val now = "decor=${decor.width}x${decor.height} content=${view.width}x${view.height} " +
                    "attrs=[${a?.width}x${a?.height} flags=${a?.flags?.let { Integer.toHexString(it) }} soft=${a?.softInputMode} " +
                    "grav=${a?.gravity} x=${a?.x} y=${a?.y}] insets=${decor.rootWindowInsets?.let { "${it.systemWindowInsetTop},${it.systemWindowInsetBottom},ime=${it.isVisible(android.view.WindowInsets.Type.ime())}" }} " +
                    "req=${decor.isLayoutRequested} mws=${Integer.toHexString(decor.measuredWidthAndState)} mhs=${Integer.toHexString(decor.measuredHeightAndState)} " +
                    "root=${rootFields(decor.parent)} writes=$writesSinceLayout"
                writesSinceLayout = 0
                if (history.size < 12 || now != last) history += "L$layouts t=${SystemClock.uptimeMillis()} $now"
                last = now
                if (layouts >= LIMIT) throw Runaway("$layouts layout passes")
            }
            val onDraw = ViewTreeObserver.OnDrawListener { draws++ }
            decor.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
            decor.viewTreeObserver.addOnDrawListener(onDraw)
            onDispose {
                decor.viewTreeObserver.removeOnGlobalLayoutListener(onLayout)
                decor.viewTreeObserver.removeOnDrawListener(onDraw)
            }
        }
    }

    private fun rssMb(): Long = java.io.File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmRSS") }
        ?.filter { it.isDigit() }?.toLong()?.div(1024) ?: -1

    @Test fun dialogVariants() {
        var variant by mutableStateOf(-1)
        compose.setContent {
            VeditTheme {
                val v = variant
                if (v >= 0) {
                    val props = if (v == 99) DialogProperties(usePlatformDefaultWidth = false) else DialogProperties()
                    AlertDialog(
                        onDismissRequest = { variant = -1 },
                        properties = props,
                        title = { Text("Volume") },
                        text = {
                            Watch()
                            var value by remember { mutableStateOf("100") }
                            when (v) {
                                0 -> BasicTextField(value, { value = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                1 -> OutlinedTextField(value, { value = it }, label = { Text("Percent, 0 to 1000") }, singleLine = true, supportingText = {}, modifier = Modifier.fillMaxWidth())
                                2 -> BasicTextField(value, { value = it }, singleLine = true, modifier = Modifier.width(120.dp))
                                3 -> OutlinedTextField(value, { value = it }, label = { Text("Percent: 0 is silent, 100 as recorded, up to 1000") }, singleLine = true, supportingText = {}, modifier = Modifier.fillMaxWidth())
                                4 -> BasicTextField(value, { value = it }, singleLine = false, modifier = Modifier.fillMaxWidth())
                                5 -> Text("Percent, 0 to 1000")
                            }
                        },
                        confirmButton = { Button(onClick = { variant = -1 }) { Text("Set") } },
                        dismissButton = { TextButton(onClick = { variant = -1 }) { Text("Cancel") } },
                    )
                }
            }
        }
        compose.waitForIdle()
        val observer = Snapshot.registerGlobalWriteObserver { obj ->
            writesSinceLayout++
            if (layouts >= 5) {
                val key = obj.javaClass.simpleName + " " + Throwable().stackTrace.drop(1)
                    .filterNot { it.className.startsWith("androidx.compose.runtime.snapshots") }
                    .take(14).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                writeStacks[key] = (writeStacks[key] ?: 0) + 1
            }
        }
        val names = listOf("basic field first", "field short label", "basic field 120dp", "field long label", "basic field multiline", "text only")
        for (v in names.indices) {
            history = ArrayList(); layouts = 0; draws = 0; writeStacks.clear(); writesSinceLayout = 0
            System.gc(); System.runFinalization()
            val before = rssMb()
            val outcome = try {
                variant = v
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(2_000)
                compose.waitForIdle()
                "settled"
            } catch (e: Throwable) {
                if (generateSequence(e) { it.cause }.any { it is Runaway }) "RUNAWAY" else "error ${e.javaClass.simpleName}: ${e.message?.take(200)}"
            }
            val after = rssMb()
            report.append("\n== ${names[v]}: $outcome, $layouts layouts, $draws draws, RSS $before → $after MB\n")
            history.take(8).forEach { report.append("   ").append(it).append('\n') }
            writeStacks.entries.take(6).forEach { (k, n) -> report.append("   WRITE x$n $k\n") }
            runCatching { variant = -1; compose.waitForIdle() }
        }
        observer.dispose()
        fail("DIALOG PROBE$report")
    }

    private companion object {
        const val LIMIT = 25
        val ROOT_FIELDS = setOf("mWidth", "mHeight", "mForceNextWindowRelayout", "mWindowAttributesChanged", "mLayoutRequested",
            "mFullRedrawNeeded", "mWinFrame", "mPendingBackDropFrame", "mRelayoutRequested", "mFirst", "mSyncSeqId", "mLastSyncSeqId",
            "mWindowAttributesChangesFlag", "mViewVisibility", "mAppVisible", "mStopped", "mPendingTransaction", "mSurfaceSize")
    }
}
