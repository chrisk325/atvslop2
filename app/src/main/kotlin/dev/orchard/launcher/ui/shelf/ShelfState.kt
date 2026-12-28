package dev.orchard.launcher.ui.shelf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.SolidGlassSource
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo

/**
 * The Top Shelf: artwork behind Home, and the highlighted Dock app's titles above the Dock.
 *
 * HomeState owns where focus is. It calls [show] whenever the highlighted Dock app changes, [enter] when focus moves up
 * out of the Dock and [exit] when it comes back. While entered it forwards every key to [onKey]; a false for Down or
 * Back means "leave the shelf". How far the shelf has taken over the screen is HomeState.immersion.
 */
@Stable
class ShelfState(private val launcher: LauncherState) : KeyTarget {
    /** The blurred scene behind Home; the Dock's glass samples it. Never changes identity. */
    val glass: GlassSource = SolidGlassSource(TvColors.Panel)

    var app by mutableStateOf<AppInfo?>(null)
        private set

    /** Whether the highlighted app has any titles to move up to. */
    val canEnter: Boolean get() = false

    fun show(app: AppInfo?) {
        this.app = app
    }

    fun enter() {}
    fun exit() {}

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean = false
}

/** Full-screen artwork, sharp behind the Dock and dissolving to blur as the grid scrolls in. Bottom layer of Home. */
@Composable
fun ShelfBackground(launcher: LauncherState) {}

/** The highlighted app's titles. Drawn above [ShelfBackground], below the Dock. */
@Composable
fun TopShelf(launcher: LauncherState) {}

/** Clock (and connection state) in the top-right corner. Top layer of Home. */
@Composable
fun StatusBar(launcher: LauncherState) {}
