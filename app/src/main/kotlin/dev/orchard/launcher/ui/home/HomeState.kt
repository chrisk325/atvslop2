package dev.orchard.launcher.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Rect
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey

/** Where focus is on Home, how far the page has scrolled, and edit mode. */
@Stable
class HomeState(private val launcher: LauncherState) : KeyTarget {
    /** 0 = the Dock rests at the bottom under the Top Shelf; 1 = the shelf fills the screen and the Dock is gone. */
    val immersion = Animatable(0f)

    /** Page scroll in canvas points; 0 = Dock at rest. */
    val scroll = Animatable(0f)

    /** 0 at the Dock .. 1 once the first grid row has focus. Drives the background's blur and the shelf sliding away. */
    val depth: Float get() = 0f

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean = false

    /** Back to the first Dock icon, scrolling and leaving edit mode as needed. */
    fun returnToTop() {}

    /** Icons start to wobble and the tile with this key (GridNode.key, or an app id in the Dock) is picked up. */
    fun beginEditing(key: String) {}

    /** Where a tile currently is on the canvas, in px at focus scale 1, or null when off screen. */
    fun rectOf(key: String): Rect? = null

    /** Moves focus to a tile, scrolling to it; used after an overlay changed the layout. */
    fun focus(key: String) {}
}
