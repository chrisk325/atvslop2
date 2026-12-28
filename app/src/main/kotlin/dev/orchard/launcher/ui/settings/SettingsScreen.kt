package dev.orchard.launcher.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey

@Stable
class SettingsState(val launcher: LauncherState, val entry: OverlayEntry, val overlay: Overlay.Settings) : KeyTarget {
    override fun onKey(key: TvKey, phase: KeyPhase): Boolean = false
}

@Composable
fun SettingsScreen(state: SettingsState) {}
