package dev.orchard.launcher.input

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Which way focus last travelled. Tiles read it when they gain focus to tilt towards where it came from, standing in
 * for the finger position a Siri Remote would report. The root updates it before each key is handled.
 */
@Stable
class FocusHint {
    var dx = 0f
        private set
    var dy = 0f
        private set

    /** Bumped when a direction leads nowhere: the focused tile leans that way and springs back. */
    var edgeBumps by mutableIntStateOf(0)
        private set

    fun moving(key: TvKey) {
        dx = when (key) { TvKey.Left -> -1f; TvKey.Right -> 1f; else -> 0f }
        dy = when (key) { TvKey.Up -> -1f; TvKey.Down -> 1f; else -> 0f }
    }

    fun edge() {
        edgeBumps++
    }
}

val LocalFocusHint = staticCompositionLocalOf { FocusHint() }
