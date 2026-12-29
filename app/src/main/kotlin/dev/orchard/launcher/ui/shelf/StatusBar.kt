package dev.orchard.launcher.ui.shelf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.model.NetworkState
import kotlinx.coroutines.delay
import java.time.LocalTime

/** The time of day; replaced in captures so every picture says the same. */
fun interface WallClock {
    fun now(): LocalTime
}

val LocalWallClock = staticCompositionLocalOf { WallClock { LocalTime.now() } }

/** Clock (and connection state) in the top-right corner. Top layer of Home. */
@Composable
fun StatusBar(launcher: LauncherState) {
    val clock = LocalWallClock.current
    val settings = launcher.settings
    var time by remember { mutableStateOf(clock.now()) }
    var offline by remember { mutableStateOf(false) }
    val resumed = launcher.resumed
    if (settings.showClock) {
        LaunchedEffect(resumed, clock) {
            while (resumed) {
                time = clock.now()
                delay(60_000L - time.second * 1_000L - time.nano / 1_000_000L)
            }
        }
    }
    LaunchedEffect(resumed) {
        while (resumed) {
            offline = launcher.services.system.networkState() == NetworkState.Offline
            delay(NETWORK_POLL_MS)
        }
    }
    if (!settings.showClock && !offline) return

    Box(Modifier.fillMaxSize().graphicsLayer {
        // The grid's first row comes up to the same corner.
        val gone = (launcher.home.depth * 2f).coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = 1f - gone
        translationY = -40.dp.toPx() * gone
    }) {
        Row(
            Modifier.align(Alignment.TopEnd).padding(top = 34.dp, end = Tv.SafeX),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (offline) {
                Spacer(Modifier.size(52.dp).semantics { contentDescription = "No Internet connection" }.drawWithCache {
                    onDrawBehind { drawOffline(TvColors.Label) }
                })
            }
            if (settings.showClock) TvText(formatTime(time, settings.clock24h), ClockStyle)
        }
    }
}

internal fun formatTime(time: LocalTime, use24h: Boolean): String {
    val hour = if (use24h) time.hour else (time.hour + 11) % 12 + 1
    val minute = time.minute.toString().padStart(2, '0')
    return "${if (use24h) hour.toString().padStart(2, '0') else hour.toString()}:$minute"
}

/** To be read from across the room. */
private val ClockStyle = TvType.Title1.copy(fontWeight = FontWeight.Bold)
private const val NETWORK_POLL_MS = 15_000L
