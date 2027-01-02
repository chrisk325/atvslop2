package dev.orchard.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.design.LocalGlassSource
import dev.orchard.launcher.design.LocalGlassTier
import dev.orchard.launcher.design.LocalScreenGrabber
import dev.orchard.launcher.design.LocalTileStyle
import dev.orchard.launcher.design.LocalTypesetter
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.ScreenGrabber
import dev.orchard.launcher.design.TileStyle
import dev.orchard.launcher.design.TvCanvas
import dev.orchard.launcher.design.Typesetter
import dev.orchard.launcher.design.drawBlurred
import dev.orchard.launcher.design.inPrism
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
import dev.orchard.launcher.ui.overlay.ScreensaverTimer
import dev.orchard.launcher.ui.overlay.Switcher
import dev.orchard.launcher.ui.overlay.SwitcherState
import dev.orchard.launcher.ui.prism.PrismHome
import dev.orchard.launcher.ui.prism.PrismMenu
import dev.orchard.launcher.ui.prism.PrismMetrics
import dev.orchard.launcher.ui.prism.PrismPanel
import dev.orchard.launcher.ui.prism.PrismPanelState
import dev.orchard.launcher.ui.search.SearchScreen
import dev.orchard.launcher.ui.search.SearchState
import dev.orchard.launcher.ui.settings.SettingsScreen
import dev.orchard.launcher.ui.settings.SettingsState
import kotlinx.coroutines.launch

@Composable
fun LauncherRoot(launcher: LauncherState, grabber: ScreenGrabber, glassTier: GlassTier) {
    val settings = launcher.settings
    val prism = settings.prism
    val tileStyle = remember(settings.iconTilt, settings.reduceMotion, prism) {
        if (prism) TileStyle(tilt = false, scale = PrismMetrics.ICON_SCALE, ring = launcher.prism::accentColor, gloss = false, labels = true)
        else TileStyle(tilt = settings.iconTilt && !settings.reduceMotion)
    }
    // Prism's glass bends light without shader programs, so it looks the same on every TV.
    val tier = if (prism) settings.glass.inPrism() else glassTier
    val context = LocalContext.current.applicationContext
    TvCanvas {
        val density = LocalDensity.current
        val typesetter = remember(density) { Typesetter(context, density) }
        SideEffect { launcher.typesetter = typesetter }
        CompositionLocalProvider(
            LocalTypesetter provides typesetter,
            LocalFocusHint provides launcher.hint,
            LocalGlassTier provides tier,
            LocalTileStyle provides tileStyle,
            LocalScreenGrabber provides grabber,
            LocalGlassSource provides if (prism) launcher.prism.glass else launcher.shelf.glass,
        ) {
            LaunchedEffect(launcher.ready) {
                if (launcher.ready && !launcher.settings.onboardingDone && launcher.topOverlay == null) launcher.open(Overlay.Onboarding)
            }
            LaunchedEffect(launcher.ready, launcher.settings.onboardingDone) { if (launcher.ready && launcher.settings.onboardingDone) launcher.offerToOptimize() }
            LaunchedEffect(launcher.resumed) { if (launcher.resumed) launcher.services.optimizer.resumed() }
            Box(Modifier.fillMaxSize().background(Color.Black).then(if (launcher.described) Modifier else Modifier.clearAndSetSemantics {})) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val zoom = launcher.launchProgress.value
                    val cover = launcher.overlays.firstOrNull()
                    val covered = cover?.presence?.value ?: 0f
                    // Comes a little closer, so its edges never show. Under a menu it holds still: the held icon lies on its own tile.
                    val approach = if (cover?.prism == true && cover.backdrop == OverlayBackdrop.Dim && cover.overlay !is Overlay.ContextMenu && cover.overlay !is Overlay.Folder) 0.035f
                    else if (cover?.backdrop == OverlayBackdrop.Dim || cover?.overlay is Overlay.ContextMenu) 0f else 0.05f
                    val s = 1f + approach * covered + 0.14f * zoom
                    scaleX = s
                    scaleY = s
                    // Before onboarding there is no Home to catch a glimpse of.
                    val tooEarly = cover == null && !settings.onboardingDone
                    alpha = if (tooEarly || cover?.hidesBelow() == true || zoom >= 1f) 0f else 1f
                }) {
                    if (launcher.ready) if (prism) PrismHome(launcher) else HomeScreen(launcher)
                }
                launcher.overlays.forEach { entry -> key(entry.serial) { OverlayLayer(launcher, entry, grabber) } }
                LaunchZoom(launcher)
            }
            ScreensaverTimer(launcher)
        }
    }
}

/** Nothing below shows through any more, so it need not be drawn. */
private fun OverlayEntry.hidesBelow(): Boolean = when (backdrop) {
    OverlayBackdrop.Blur -> presence.value >= 1f && frozen.image != null && frozen.reveal.value >= 1f
    OverlayBackdrop.Opaque -> presence.value >= 1f
    OverlayBackdrop.Dim -> false
}

@Composable
private fun OverlayLayer(launcher: LauncherState, entry: OverlayEntry, grabber: ScreenGrabber) {
    LaunchedEffect(entry) {
        if (entry.backdrop != OverlayBackdrop.Opaque) launch { entry.frozen.capture(grabber, light = entry.prism) }
    }
    LaunchedEffect(entry.closing) {
        val slow = entry.overlay == Overlay.Screensaver || entry.overlay == Overlay.Optimize
        if (entry.closing) {
            entry.presence.animateTo(0f, if (slow) Motion.fade(500) else Motion.panelOut())
            launcher.remove(entry)
        } else {
            val springs = launcher.settings.prism && !launcher.settings.reduceMotion &&
                (entry.overlay is Overlay.ContextMenu || entry.overlay == Overlay.ControlCenter || entry.overlay is Overlay.Folder)
            entry.presence.animateTo(1f, if (slow) Motion.fade(1200) else if (springs) Motion.pop() else Motion.panelIn())
        }
    }
    CompositionLocalProvider(LocalGlassSource provides entry.frozen) {
        Box(Modifier.fillMaxSize().drawWithContent {
            // An overlay completely behind another one's frozen screen costs nothing.
            if (launcher.overlays.any { it.serial > entry.serial && it.hidesBelow() }) return@drawWithContent
            val shown = entry.presence.value.coerceIn(0f, 1f)
            when (entry.backdrop) {
                OverlayBackdrop.Blur -> {
                    entry.frozen.image?.let { drawBlurred(it, alpha = shown * entry.frozen.reveal.value) }
                    drawRect(Color.Black, alpha = 0.34f * shown)
                }
                OverlayBackdrop.Dim -> drawRect(Color.Black, alpha = (if (!entry.prism) 0.28f else if (entry.overlay is Overlay.Folder) 0.72f else 0.5f) * shown)
                OverlayBackdrop.Opaque -> Unit
            }
            drawContent()
        }) {
            when (val state = entry.state) {
                is ContextMenuState -> if (entry.prism) PrismMenu(state) else ContextMenu(state)
                is FolderState -> FolderOverlay(state)
                is SwitcherState -> Switcher(state)
                is ControlCenterState -> ControlCenter(state)
                is PrismPanelState -> PrismPanel(state)
                is SearchState -> SearchScreen(state)
                is SettingsState -> SettingsScreen(state)
                is OnboardingState -> OnboardingScreen(state)
                is ScreensaverState -> Screensaver(state)
            }
        }
    }
}
