package dev.orchard.launcher.ui.shelf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.Weather
import java.time.LocalTime
import kotlinx.coroutines.delay

/** The time of day; replaced in captures so every picture says the same. */
fun interface WallClock {
    fun now(): LocalTime
}

val LocalWallClock = staticCompositionLocalOf { WallClock { LocalTime.now() } }

/** The weather in the top-left corner, the clock (and connection state) in the top-right one. Top layer of Home. */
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
    val source = launcher.services.weather
    if (settings.showWeather) {
        LaunchedEffect(resumed) {
            while (resumed) {
                source.refresh()
                delay(WEATHER_MS)
            }
        }
    }
    val weather = source.weather.collectAsState().value.takeIf { settings.showWeather }
    if (!settings.showClock && !offline && weather == null) return

    Box(Modifier.fillMaxSize().graphicsLayer {
        // The grid's first row comes up to the same corner.
        val gone = (launcher.home.depth * 2f).coerceIn(0f, 1f)
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = 1f - gone
        translationY = -40.dp.toPx() * gone
    }) {
        if (weather != null) WeatherView(weather, settings.usesFahrenheit, Modifier.padding(top = 34.dp, start = Tv.SafeX))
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

@Composable
private fun WeatherView(weather: Weather, fahrenheit: Boolean, modifier: Modifier) {
    val shown = remember { Moving(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, Motion.dissolve()) }
    Row(
        modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = shown.value.coerceIn(0f, 1f)
            }
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(80.dp).drawBehind { drawSky(weather.sky, weather.night) })
        TvText(weather.degrees(fahrenheit), ClockStyle)
        Column {
            TvText(weather.title, SkyStyle)
            TvText(weather.place, TvType.Caption1, Modifier.widthIn(max = 420.dp), color = { TvColors.SecondaryLabel })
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
private val SkyStyle = TvType.Body.copy(fontWeight = FontWeight.SemiBold)
private const val WEATHER_MS = 60_000L
private const val NETWORK_POLL_MS = 15_000L
