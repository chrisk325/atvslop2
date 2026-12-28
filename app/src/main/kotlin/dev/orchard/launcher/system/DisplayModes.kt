package dev.orchard.launcher.system

import android.os.Build
import android.view.Display
import android.view.Window

data class ScreenMode(val id: Int, val width: Int, val height: Int, val rate: Float)

/**
 * The mode the launcher should ask for, or null to leave the display alone. HDMI goes black for a second or more when
 * its rate changes, and would do so again for every app opened. That is only worth it to get out of a film rate (24 to
 * 30 Hz) that some player left behind; anything else is taken only when the switch is [seamless].
 */
fun betterMode(current: ScreenMode, modes: List<ScreenMode>, seamless: Set<Float> = emptySet()): ScreenMode? = modes
    .filter { it.width == current.width && it.height == current.height && it.rate > current.rate + 1f }
    .filter { current.rate < 49f || seamless.any { rate -> kotlin.math.abs(rate - it.rate) < 0.1f } }
    .maxByOrNull { it.rate }

fun requestSmoothestMode(window: Window) {
    @Suppress("DEPRECATION")
    val display = window.windowManager.defaultDisplay
    fun Display.Mode.plain() = ScreenMode(modeId, physicalWidth, physicalHeight, refreshRate)
    val current = display.mode
    val seamless = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) current.alternativeRefreshRates.toSet() else emptySet()
    val better = betterMode(current.plain(), display.supportedModes.map { it.plain() }, seamless) ?: return
    window.attributes = window.attributes.apply { preferredDisplayModeId = better.id }
}
