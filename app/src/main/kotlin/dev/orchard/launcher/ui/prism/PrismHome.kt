package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.ui.home.EditHints
import dev.orchard.launcher.ui.home.HomePage
import dev.orchard.launcher.ui.overlay.ramp

/** Prism, from the wallpaper up. Everything that moves is a layer; moving one draws nothing again. */
@Composable
fun PrismHome(launcher: LauncherState) {
    val prism = launcher.prism
    val density = LocalDensity.current.density
    SideEffect { prism.density = density }
    PrismBackdrop(prism)
    // Two pages side by side; the bar stays where it is while they pass below it.
    Box(Modifier.fillMaxSize().graphicsLayer {
        val away = prism.sheet.value
        translationX = -PAGE * away * density
        val s = 1f - 0.1f * away
        scaleX = s
        scaleY = s
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = 1f - ramp(away, 0f, 0.6f)
    }) {
        PrismHero(launcher)
        PrismRows(launcher)
        PrismStrip(prism)
    }
    if (prism.sheetReady) Sheet(launcher)
    PrismBar(launcher)
    LaunchedEffect(launcher.resumed) { if (!launcher.resumed) launcher.home.finishEditing() }
    EditHints(launcher.home)
}

/** How far apart the two pages are. Less than a screen: they fade as well, and would otherwise have to rush. */
private const val PAGE = 620f

/** Every app and folder. */
@Composable
private fun Sheet(launcher: LauncherState) {
    val prism = launcher.prism
    val home = launcher.home
    Box(Modifier.fillMaxSize().graphicsLayer {
        val here = prism.sheet.value
        translationX = (1f - here) * PAGE * density
        val s = 0.88f + 0.12f * here
        scaleX = s
        scaleY = s
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = ramp(here, 0.3f, 0.9f)
    }) {
        HomePage(home, null, null)
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = home.pageOffset * density }) {
            if (home.hasDock) {
                TvText("Favorites", HeadingStyle, Modifier.offset(80.dp, (home.geometry.dockTop - 22f).dp))
                TvText("All Apps", HeadingStyle, Modifier.offset(80.dp, (home.geometry.dockBottom + 14f).dp))
            } else TvText("All Apps", HeadingStyle, Modifier.offset(80.dp, (home.geometry.dockTop - 22f).dp))
        }
    }
}

private val HeadingStyle = TvType.Callout.copy(fontWeight = FontWeight.Bold)
