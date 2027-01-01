package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.R
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.ui.shelf.formatTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Drifting artwork and a large clock. Any button wakes the TV and does nothing else. */
@Stable
class ScreensaverState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    private var woken = false

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        // Closing on the press would send the rest of the same click to what is below. The release of the click that
        // started the screensaver arrives here too, and must not end it.
        if (phase == KeyPhase.Press) woken = true
        if (phase == KeyPhase.Release && woken) launcher.close(entry)
        return true
    }
}

/** A picture and when it appeared, in seconds on the screensaver's clock. */
private class Slide(val scene: SceneArt, val title: String?, val since: Float, val serial: Int)

private const val SLIDE_SECONDS = 16f
private const val FADE_SECONDS = 3f

@Composable
fun Screensaver(state: ScreensaverState) {
    val launcher = state.launcher
    val still = launcher.settings.reduceMotion
    val time = remember { mutableFloatStateOf(0f) }
    var current by remember { mutableStateOf<Slide?>(null) }
    var previous by remember { mutableStateOf<Slide?>(null) }

    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time.floatValue = (it - start) / 1e9f }
    }
    LaunchedEffect(Unit) {
        val artwork = launcher.services.artwork
        val loaders: List<Pair<String?, suspend () -> SceneArt?>> =
            interleave(
                artwork.wallpapers.shuffled().map { null to suspend { artwork.wallpaper(it.id) } },
                launcher.shelves.values.flatMap { it.rows }.filter { it.kind == ShelfRowKind.ContinueWatching }.flatMap { it.items }
                    .mapNotNull { item -> item.artUri?.let { uri -> item.title to suspend { artwork.scene(uri) } } },
            )
        var serial = 0
        while (loaders.isNotEmpty()) {
            val (title, load) = loaders[serial % loaders.size]
            val scene = load()
            if (scene == null) {
                serial++
                delay(500)
                continue
            }
            // The next picture is decoded well before it is due; wait out the rest of this one's turn.
            current?.let { delay(((it.since + SLIDE_SECONDS - time.floatValue) * 1000).toLong().coerceAtLeast(0)) }
            previous = current
            current = Slide(scene, title, if (serial == 0) -FADE_SECONDS else time.floatValue, serial)
            serial++
            delay((FADE_SECONDS * 1000).toLong() + 200)
            previous = null
        }
    }

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = state.entry.presence.value.coerceIn(0f, 1f)
        }.background(Color.Black).drawWithCache {
            val shade = Brush.linearGradient(
                0f to Color.Black.copy(alpha = 0.5f), 0.55f to Color.Transparent,
                start = Offset(0f, size.height), end = Offset(size.width * 0.45f, size.height * 0.2f),
            )
            onDrawBehind {
                val now = time.floatValue
                previous?.let { drawSlide(it, now, 1f, still) }
                current?.let { drawSlide(it, now, smooth(ramp(now, it.since, it.since + FADE_SECONDS)), still) }
                drawRect(shade)
            }
        }
    ) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 96.dp, bottom = 84.dp).graphicsLayer {
                // Wanders by a few points over minutes, so no pixel shows the clock forever.
                val t = time.floatValue
                translationX = 14f * sin(t / 47f * 2 * PI.toFloat()) * density
                translationY = 10f * (cos(t / 61f * 2 * PI.toFloat()) - 1f) * density
            }
        ) {
            val now by rememberMinute()
            TvText(formatTime(now, launcher.settings.clock24h), ClockStyle, Modifier.padding(bottom = 2.dp))
            TvText(dateText(), TvType.Callout, Modifier.padding(start = 8.dp))
        }
        // The caption belongs to the picture and changes with it.
        listOfNotNull(previous, current).forEach { slide ->
            key(slide.serial) {
                if (slide.title != null) {
                    TvText(
                        slide.title, TvType.Caption1, color = { TvColors.Label.copy(alpha = 0.8f) },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 96.dp, bottom = 92.dp).graphicsLayer {
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            val t = time.floatValue
                            val leaving = current?.takeIf { it !== slide }
                            alpha = ramp(t, slide.since + 1f, slide.since + FADE_SECONDS) * (if (leaving == null) 1f else 1f - ramp(t, leaving.since, leaving.since + 1f))
                        },
                    )
                }
            }
        }
    }
}

private fun <T> interleave(a: List<T>, b: List<T>): List<T> = (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }

private fun smooth(x: Float) = x * x * (3 - 2 * x)

/** A slow push in or pull out with a sideways drift, different for each picture. */
private fun DrawScope.drawSlide(slide: Slide, now: Float, alpha: Float, still: Boolean) {
    val t = if (still) 0.5f else (now - slide.since) / (SLIDE_SECONDS + FADE_SECONDS)
    val zoom = if (slide.serial % 2 == 0) mix(1.06f, 1.18f, t) else mix(1.18f, 1.06f, t)
    val drift = if (slide.serial % 4 < 2) 1f else -1f
    val image = slide.scene.sharp
    val scale = maxOf(size.width / image.width, size.height / image.height) * zoom
    val slackX = (image.width * scale - size.width) / 2
    val slackY = (image.height * scale - size.height) / 2
    // Fractional placement through a transform: whole-pixel steps would show at this speed.
    withTransform({
        translate(-slackX + slackX * 0.6f * drift * (t * 2 - 1), -slackY - slackY * 0.4f * (t * 2 - 1))
        scale(scale, scale, Offset.Zero)
    }) { drawImage(image, dstSize = IntSize(image.width, image.height), alpha = alpha, filterQuality = FilterQuality.Low) }
}

@OptIn(ExperimentalTextApi::class)
private val ClockStyle = TextStyle(
    fontFamily = FontFamily(
        Font(R.font.inter_variable, FontWeight.ExtraLight, variationSettings = FontVariation.Settings(FontVariation.weight(230), FontVariation.Setting("opsz", 32f)))
    ),
    fontWeight = FontWeight.ExtraLight, fontSize = 168.sp, lineHeight = 176.sp, letterSpacing = (-6).sp,
)

/** Starts the screensaver when the remote has not been touched for as long as Settings says. */
@Composable
fun ScreensaverTimer(launcher: LauncherState) {
    LaunchedEffect(launcher) {
        val idle = snapshotFlow {
            val blocked = !launcher.resumed || launcher.launchSource != null || launcher.textInputActive ||
                launcher.topOverlay?.overlay.let { it == Overlay.Onboarding || it == Overlay.Optimize || it == Overlay.Screensaver }
            // The time of the last input is part of the value so that every press starts the wait again.
            if (blocked) null else launcher.settings.screensaverMinutes to launcher.lastInput
        }
        val playing = launcher.services.nowPlaying.nowPlaying.map { it?.isPlaying == true }.distinctUntilChanged()
        idle.combine(playing) { wait, busy -> wait.takeUnless { busy } }.collectLatest { wait ->
            val minutes = wait?.first ?: 0
            if (minutes > 0) {
                delay(minutes * 60_000L)
                launcher.open(Overlay.Screensaver)
            }
        }
    }
}
