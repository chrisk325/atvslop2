package dev.orchard.launcher.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.ui.shelf.ShelfBackground
import dev.orchard.launcher.ui.shelf.StatusBar
import dev.orchard.launcher.ui.shelf.TopShelf

@Composable
fun HomeScreen(launcher: LauncherState) {
    ShelfBackground(launcher)
    TopShelf(launcher)
    HomePage(launcher.home, launcher.shelf.glassAtTop, launcher.shelf.glassInGrid)
    LaunchedEffect(launcher.resumed) { if (!launcher.resumed) launcher.home.finishEditing() }
    StatusBar(launcher)
    EditHints(launcher.home)
}

/** The Dock and the grid: one tall page. Scrolling moves this one layer; nothing in it is measured or composed for it. */
@Composable
internal fun HomePage(home: HomeState, glassAtTop: GlassSource?, glassInGrid: GlassSource?) {
    val density = LocalDensity.current.density
    SideEffect { home.density = density }
    LaunchedEffect(home) { home.arrive() }
    LaunchedEffect(home) { home.stream() }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            translationY = home.pageOffset * density
            alpha = (1f - 1.2f * home.immersion.value).coerceIn(0f, 1f)
        }
    ) {
        if (glassAtTop != null && glassInGrid != null) DockPane(home, glassAtTop, glassInGrid)
        home.composed.forEach { tile -> key(tile) { HomeTile(home, tile) } }
    }
}

/**
 * The Dock's glass, drawn twice: as it looks at the top and as it looks above the grid. Each is kept as a finished
 * picture, and while the page scrolls one only dissolves into the other. Glass that really followed what is behind it
 * would have to be made anew for every frame.
 */
@Composable
private fun DockPane(home: HomeState, glassAtTop: GlassSource, glassInGrid: GlassSource) {
    val geometry = home.geometry
    val shown = remember { Moving(if (home.hasDock) 1f else 0f) }
    LaunchedEffect(home.hasDock) { shown.animateTo(if (home.hasDock) 1f else 0f, Motion.fade()) }
    val present by remember { derivedStateOf { home.hasDock || shown.value > 0f } }
    if (!present) return
    val scrolled by remember { derivedStateOf { home.veil > 0f } }
    Box(
        Modifier
            .zIndex(-2f)
            .offset(HomeGeometry.PANE_LEFT.dp, geometry.dockTop.dp)
            .size(HomeGeometry.PANE_WIDTH.dp, geometry.dockHeight.dp)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = home.arrival.value * shown.value
            }
    ) {
        DockGlass(home, glassAtTop, geometry.dockTop) { if (home.veil < 1f) 1f else 0f }
        // Not even prepared before it is needed: at rest it would only cost time and memory.
        Box(Modifier.matchParentSize().drawWithContent { if (scrolled) drawContent() }) {
            DockGlass(home, glassInGrid, geometry.dockTop - geometry.firstScroll(home.hasDock)) { home.veil }
        }
    }
}

/** The Dock's glass with its top at [top] on the screen, whatever the page does. */
@Composable
private fun DockGlass(home: HomeState, source: GlassSource, top: Float, opacity: () -> Float) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                // A picture of its own, which moving or fading does not touch.
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = opacity()
            }
            .glass(radius = HomeGeometry.PANE_RADIUS.dp, origin = { Offset(HomeGeometry.PANE_LEFT, top) * home.density }, source = source)
    )
}
