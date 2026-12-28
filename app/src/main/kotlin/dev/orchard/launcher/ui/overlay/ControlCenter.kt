package dev.orchard.launcher.ui.overlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey

@Stable
class ControlCenterState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    override fun onKey(key: TvKey, phase: KeyPhase): Boolean = false
}

@Composable
fun ControlCenter(state: ControlCenterState) {}
