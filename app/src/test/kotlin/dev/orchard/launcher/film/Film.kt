package dev.orchard.launcher.film

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.orchard.launcher.LauncherRoot
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.design.Hardware
import dev.orchard.launcher.design.ScreenGrabber
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.ui.shelf.LocalWallClock
import dev.orchard.launcher.ui.shelf.WallClock
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.time.LocalTime

/**
 * Drives the real launcher UI on a virtual clock and photographs it, one frame per 1/60 s. What comes out is exactly
 * what the UI code draws for each moment, independent of how fast this machine is.
 *
 * Stills and clips go to `captures/` at the repo root.
 */
class Film(val rule: AndroidComposeTestRule<*, out ComponentActivity>, val world: FakeWorld = FakeWorld(), private val tier: GlassTier = GlassTier.Liquid) {
    lateinit var launcher: LauncherState
        private set
    private lateinit var view: View
    private var recorder: Process? = null
    private var sink: OutputStream? = null
    private val dir = File(System.getProperty("captures.dir") ?: "../captures").apply { mkdirs() }

    private val grabber = ScreenGrabber { w, h -> Bitmap.createScaledBitmap(frame(), w, h, true) }

    fun start() {
        Hardware.disabled = true
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val scope = rememberCoroutineScope()
            launcher = remember { LauncherState(world.services, scope) { rule.mainClock.currentTime } }
            view = LocalView.current
            CompositionLocalProvider(LocalWallClock provides WallClock { LocalTime.of(9, 41) }) { LauncherRoot(launcher, grabber, tier) }
        }
        run(50)
    }

    /** Photographs the window as it is now. */
    fun frame(): Bitmap = rule.onRoot().captureToImage().asAndroidBitmap()

    /** Lets [ms] of animation pass, filming it when recording. */
    fun run(ms: Int) {
        // Off-device nothing announces state written outside composition, and without that it would not recompose.
        rule.runOnUiThread { Snapshot.sendApplyNotifications() }
        var left = ms
        while (left > 0) {
            rule.mainClock.advanceTimeByFrame()
            sink?.let { write(it) }
            left -= 16
        }
    }

    fun still(name: String) {
        File(dir, "$name.png").outputStream().use { frame().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun record(name: String) {
        val file = File(dir, "$name.mp4")
        recorder = ProcessBuilder(
            "ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "bgra", "-s", "1920x1080", "-r", "60", "-i", "-",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "17", "-pix_fmt", "yuv420p", "-movflags", "+faststart", file.path,
        ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start()
        sink = recorder!!.outputStream.buffered(1 shl 20)
    }

    fun cut() {
        sink?.close()
        check(recorder?.waitFor() == 0) { "ffmpeg failed" }
        sink = null
        recorder = null
    }

    private var pixels: ByteBuffer? = null

    private fun write(out: OutputStream) {
        val bitmap = frame()
        val buffer = pixels ?: ByteBuffer.allocate(bitmap.byteCount).also { pixels = it }
        buffer.rewind()
        bitmap.copyPixelsToBuffer(buffer)
        bitmap.recycle()
        out.write(buffer.array())
    }

    /** A full press and release; [settle] ms of animation follow. */
    fun press(key: TvKey, settle: Int = 420) {
        rule.runOnUiThread { launcher.onKey(key, KeyPhase.Press) }
        run(80)
        rule.runOnUiThread {
            if (key == TvKey.Select || key == TvKey.Back || key == TvKey.Menu || key == TvKey.PlayPause) launcher.onKey(key, KeyPhase.Click)
            launcher.onKey(key, KeyPhase.Release)
        }
        run(settle)
    }

    fun hold(key: TvKey, settle: Int = 600) {
        rule.runOnUiThread { launcher.onKey(key, KeyPhase.Press) }
        run(480)
        rule.runOnUiThread { launcher.onKey(key, KeyPhase.LongPress) }
        run(160)
        rule.runOnUiThread { launcher.onKey(key, KeyPhase.Release) }
        run(settle)
    }

    fun ui(block: LauncherState.() -> Unit) = rule.runOnUiThread { launcher.block() }
}
