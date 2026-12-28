package dev.orchard.launcher.ui.home

import androidx.compose.runtime.Composable
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.ui.shelf.ShelfBackground
import dev.orchard.launcher.ui.shelf.StatusBar
import dev.orchard.launcher.ui.shelf.TopShelf

@Composable
fun HomeScreen(launcher: LauncherState) {
    ShelfBackground(launcher)
    TopShelf(launcher)
    StatusBar(launcher)
}
