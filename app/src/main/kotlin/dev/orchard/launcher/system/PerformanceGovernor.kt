package dev.orchard.launcher.system

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.design.resolve
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Watches the length of animated frames and says when they are too long too often to be a passing hiccup.
 *
 * Frames that stand alone, such as the first one after a pause, say nothing about how smooth motion is and are ignored.
 */
class JankMeter(
    private val window: Int = 120,
    private val lateShare: Float = 0.25f,
    private val strikesNeeded: Int = 2,
    /** Frames to let pass at first and after each verdict, while shaders compile and caches fill. */
    private val settle: Int = 90,
) {
    private var skip = settle
    private var frames = 0
    private var late = 0
    private var strikes = 0
    private var previousEnd = Long.MIN_VALUE

    /** Records one frame; true when the glass should get cheaper. All times in nanoseconds. */
    fun frame(vsync: Long, duration: Long, budget: Long): Boolean {
        val animated = previousEnd != Long.MIN_VALUE && vsync - previousEnd <= budget * 2
        previousEnd = vsync + duration
        if (!animated) return false
        if (skip > 0) {
            skip--
            return false
        }
        frames++
        if (duration * 2 > budget * 3) late++
        if (frames < window) return false
        strikes = if (late > window * lateShare) strikes + 1 else 0
        frames = 0
        late = 0
        if (strikes < strikesNeeded) return false
        strikes = 0
        skip = settle
        return true
    }
}

/**
 * What Auto falls back on. It ends at Frosted: that is one stretched picture per pane, next to nothing beside what else
 * is on screen, so a TV that still stutters would do so without the blur as well.
 */
fun GlassTier.cheaper(): GlassTier? = if (this == GlassTier.Liquid) GlassTier.Frosted else null

/**
 * With glass set to Auto, settles on the richest glass this box can move at full frame rate, and remembers it.
 * Choosing a quality in Settings makes it forget what it learned, so going back to Auto starts over. So does every
 * installation: compiled code ([dev.orchard.launcher.model.Optimizer]) or another version may well keep up with what the
 * last one did not.
 */
class PerformanceGovernor(context: Context, scope: CoroutineScope, private val settings: SettingsStore, private val lowRam: Boolean) {
    private val prefs = context.getSharedPreferences("performance", Context.MODE_PRIVATE)
    private val thread = HandlerThread("frames", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val handler = Handler(thread.looper)
    private val meter = JankMeter()
    private var window: Window? = null
    private var listening = false

    private val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

    /** The best glass Auto may still use; null until something proved too slow. */
    private var limit by mutableStateOf(
        prefs.getString(LIMIT, null)?.takeIf { prefs.getLong(INSTALLED, -1) == installed }?.let { name -> GlassTier.entries.firstOrNull { it.name == name } }
    )

    init {
        scope.launch {
            settings.settings.map { it.glass }.distinctUntilChanged().drop(1).collect {
                limit = null
                prefs.edit { remove(LIMIT) }
                listen()
            }
        }
    }

    fun tier(quality: GlassQuality): GlassTier {
        val best = quality.resolve(lowRam = lowRam)
        val limit = limit
        return if (quality == GlassQuality.Auto && limit != null && limit > best) limit else best
    }

    private var budget = 16_666_667L

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val tooSlow = meter.frame(
            vsync = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
            duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION),
            budget = budget,
        )
        if (tooSlow) stepDown()
    }

    private fun stepDown() {
        val quality = settings.settings.value.glass
        if (quality != GlassQuality.Auto) return
        val next = tier(quality).cheaper() ?: return
        limit = next
        prefs.edit { putString(LIMIT, next.name).putLong(INSTALLED, installed) }
    }

    /** Follows [window]'s frames until [unwatch]. Costs nothing unless there is a decision left to make. */
    fun watch(window: Window) {
        unwatch()
        @Suppress("DEPRECATION")
        val rate = window.windowManager.defaultDisplay.refreshRate
        if (rate > 1f) budget = (1_000_000_000L / rate).toLong()
        this.window = window
        listen()
    }

    fun unwatch() {
        if (listening) window?.removeOnFrameMetricsAvailableListener(listener)
        listening = false
        window = null
    }

    private fun listen() {
        val window = window ?: return
        val quality = settings.settings.value.glass
        val wanted = quality == GlassQuality.Auto && tier(quality).cheaper() != null
        if (wanted == listening) return
        if (wanted) window.addOnFrameMetricsAvailableListener(listener, handler) else window.removeOnFrameMetricsAvailableListener(listener)
        listening = wanted
    }

    private companion object {
        const val LIMIT = "glass_limit"
        const val INSTALLED = "glass_limit_installed"
    }
}
