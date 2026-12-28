package dev.orchard.launcher.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.ui.shelf.ShelfBackground
import dev.orchard.launcher.ui.shelf.StatusBar
import dev.orchard.launcher.ui.shelf.TopShelf

@Composable
fun HomeScreen(launcher: LauncherState) {
    ShelfBackground(launcher)
    TopShelf(launcher)
    HomePage(launcher.home)
    StatusBar(launcher)
    EditHints(launcher.home)
}

/** The Dock and the grid: one tall page. Scrolling moves this one layer; nothing in it is measured or composed for it. */
@Composable
private fun HomePage(home: HomeState) {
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
        DockPane(home)
        home.composed.forEach { tile -> key(tile) { HomeTile(home, tile) } }
    }
}

@Composable
private fun DockPane(home: HomeState) {
    val geometry = home.geometry
    if (!home.hasDock) return
    Box(
        Modifier
            .offset(HomeGeometry.PANE_LEFT.dp, geometry.dockTop.dp)
            .size(HomeGeometry.PANE_WIDTH.dp, geometry.dockHeight.dp)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = home.arrival.value
            }
            .glass(
                radius = HomeGeometry.PANE_RADIUS.dp,
                origin = { Offset(HomeGeometry.PANE_LEFT, geometry.dockTop + home.dockOffset) * home.density },
            )
    )
}
