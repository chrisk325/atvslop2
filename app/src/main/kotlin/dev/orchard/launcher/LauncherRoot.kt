package dev.orchard.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.design.LocalGlassSource
import dev.orchard.launcher.design.LocalGlassTier
import dev.orchard.launcher.design.LocalScreenGrabber
import dev.orchard.launcher.design.LocalTileStyle
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.ScreenGrabber
import dev.orchard.launcher.design.TileStyle
import dev.orchard.launcher.design.TvCanvas
import dev.orchard.launcher.design.drawBlurred
import dev.orchard.launcher.input.LocalFocusHint
import dev.orchard.launcher.ui.home.HomeScreen
import dev.orchard.launcher.ui.onboarding.OnboardingScreen
import dev.orchard.launcher.ui.onboarding.OnboardingState
import dev.orchard.launcher.ui.overlay.ContextMenu
import dev.orchard.launcher.ui.overlay.ContextMenuState
import dev.orchard.launcher.ui.overlay.ControlCenter
import dev.orchard.launcher.ui.overlay.ControlCenterState
import dev.orchard.launcher.ui.overlay.FolderOverlay
import dev.orchard.launcher.ui.overlay.FolderState
import dev.orchard.launcher.ui.overlay.LaunchZoom
import dev.orchard.launcher.ui.overlay.Screensaver
import dev.orchard.launcher.ui.overlay.ScreensaverState
import dev.orchard.launcher.ui.overlay.Switcher
import dev.orchard.launcher.ui.overlay.SwitcherState
import dev.orchard.launcher.ui.settings.SettingsScreen
import dev.orchard.launcher.ui.settings.SettingsState
import kotlinx.coroutines.launch

@Composable
fun LauncherRoot(launcher: LauncherState, grabber: ScreenGrabber, glassTier: GlassTier) {
    val settings = launcher.settings
    val tileStyle = remember(settings.iconTilt, settings.reduceMotion) { TileStyle(tilt = settings.iconTilt && !settings.reduceMotion) }
    TvCanvas {
        CompositionLocalProvider(
            LocalFocusHint provides launcher.hint,
            LocalGlassTier provides glassTier,
            LocalTileStyle provides tileStyle,
            LocalScreenGrabber provides grabber,
            LocalGlassSource provides launcher.shelf.glass,
        ) {
            LaunchedEffect(launcher.ready) {
                if (launcher.ready && !launcher.settings.onboardingDone && launcher.topOverlay == null) launcher.open(Overlay.Onboarding)
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val zoom = launcher.launchProgress.value
                    val cover = launcher.overlays.firstOrNull()
                    val covered = cover?.presence?.value ?: 0f
                    // Under a sheet that hides it, Home comes closer instead: drawing back would bare the screen's black edges.
                    val recede = when (cover?.overlay?.backdrop) {
                        OverlayBackdrop.Blur -> 0.05f
                        OverlayBackdrop.Opaque -> -0.05f
                        else -> 0f
                    }
                    val s = 1f - recede * covered + 0.14f * zoom
                    scaleX = s
                    scaleY = s
                    // Before onboarding there is no Home to catch a glimpse of.
                    val tooEarly = cover == null && !settings.onboardingDone
                    alpha = if (tooEarly || cover?.hidesBelow() == true || zoom >= 1f) 0f else 1f - 0.9f * zoom
                }) {
                    if (launcher.ready) HomeScreen(launcher)
                }
                launcher.overlays.forEach { entry -> key(entry.serial) { OverlayLayer(launcher, entry, grabber) } }
                LaunchZoom(launcher)
            }
        }
    }
}

/** Nothing below shows through any more, so it need not be drawn. */
private fun OverlayEntry.hidesBelow(): Boolean = when (overlay.backdrop) {
    OverlayBackdrop.Blur -> presence.value >= 1f && frozen.image != null && frozen.reveal.value >= 1f
    OverlayBackdrop.Opaque -> presence.value >= 1f
    OverlayBackdrop.Dim -> false
}

@Composable
private fun OverlayLayer(launcher: LauncherState, entry: OverlayEntry, grabber: ScreenGrabber) {
    LaunchedEffect(entry) {
        if (entry.overlay.backdrop != OverlayBackdrop.Opaque) launch { entry.frozen.capture(grabber) }
    }
    LaunchedEffect(entry.closing) {
        if (entry.closing) {
            entry.presence.animateTo(0f, Motion.panelOut())
            launcher.remove(entry)
        } else {
            entry.presence.animateTo(1f, Motion.panelIn())
        }
    }
    CompositionLocalProvider(LocalGlassSource provides entry.frozen) {
        Box(Modifier.fillMaxSize().drawBehind {
            val shown = entry.presence.value.coerceIn(0f, 1f)
            when (entry.overlay.backdrop) {
                OverlayBackdrop.Blur -> {
                    entry.frozen.image?.let { drawBlurred(it, alpha = shown * entry.frozen.reveal.value) }
                    drawRect(Color.Black, alpha = 0.34f * shown)
                }
                OverlayBackdrop.Dim -> drawRect(Color.Black, alpha = 0.28f * shown)
                OverlayBackdrop.Opaque -> Unit
            }
        }) {
            when (val state = entry.state) {
                is ContextMenuState -> ContextMenu(state)
                is FolderState -> FolderOverlay(state)
                is SwitcherState -> Switcher(state)
                is ControlCenterState -> ControlCenter(state)
                is SettingsState -> SettingsScreen(state)
                is OnboardingState -> OnboardingScreen(state)
                is ScreensaverState -> Screensaver(state)
            }
        }
    }
}
