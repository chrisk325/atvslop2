package dev.orchard.launcher.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Looper
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.AppSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.IntBuffer
import java.time.Duration

/** The scope OrchardApp hands out. Tests run on the main thread, so its work happens inside [eventually]. */
fun appScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/** Lets the main thread and background work run until [condition] holds. */
fun eventually(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
    val end = System.nanoTime() + timeoutMs * 1_000_000
    while (true) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        if (condition()) return
        if (System.nanoTime() > end) throw AssertionError("Never happened: $what")
        Thread.sleep(5)
    }
}

/** Gives anything that should not happen a fair chance to happen. */
fun settle(ms: Long = 700) {
    val end = System.nanoTime() + ms * 1_000_000
    while (System.nanoTime() < end) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(5)
    }
}

/**
 * Robolectric's native graphics look up Java classes on first use, which aborts the whole JVM when several worker
 * threads get there first. Touch everything on the test thread beforehand.
 */
fun warmUpGraphics() {
    val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    bitmap.copyPixelsFromBuffer(ByteBuffer.allocate(bitmap.byteCount))
    bitmap.copyPixelsToBuffer(IntBuffer.allocate(64))
    val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    checkNotNull(BitmapFactory.decodeByteArray(png, 0, png.size))
    TileBaker.bake { it.drawColor(0) }
}

class ListedApps(vararg apps: AppInfo) : AppSource {
    override val apps = MutableStateFlow<List<AppInfo>?>(apps.toList().ifEmpty { null })
}

private val plainTile by lazy { TileBaker.bake { it.drawColor(0xFF336699.toInt()) } }

fun app(packageName: String, activity: String = ".Main", label: String = packageName, removable: Boolean = true) =
    AppInfo("$packageName/$activity", packageName, label, plainTile, removable)
