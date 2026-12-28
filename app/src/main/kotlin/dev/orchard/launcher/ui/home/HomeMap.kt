package dev.orchard.launcher.ui.home

import androidx.compose.runtime.Immutable
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.moveNode
import dev.orchard.launcher.model.placeInDock
import dev.orchard.launcher.model.placeInGrid

/** A place on Home. Row 0 is the Dock; the grid starts at row 1. */
@Immutable
internal data class Slot(val row: Int, val column: Int)

/** Which tile is where: a [HomeLayout] cut into rows, without the apps that are not installed any more. */
@Immutable
internal class HomeMap(val dock: List<GridNode.App>, val grid: List<GridNode>, val columns: Int) {
    private val slots = HashMap<String, Slot>().apply {
        dock.forEachIndexed { i, node -> put(node.key, Slot(0, i)) }
        grid.forEachIndexed { i, node -> put(node.key, Slot(1 + i / columns, i % columns)) }
    }

    val nodes: List<GridNode> get() = dock + grid
    val isEmpty: Boolean get() = slots.isEmpty()
    val gridRows: Int = (grid.size + columns - 1) / columns

    operator fun contains(key: String): Boolean = key in slots

    fun slotOf(key: String): Slot? = slots[key]

    fun nodeAt(slot: Slot): GridNode? =
        if (slot.row == 0) dock.getOrNull(slot.column) else grid.getOrNull((slot.row - 1) * columns + slot.column)

    /** How many tiles [row] holds. */
    fun width(row: Int): Int = if (row == 0) dock.size else (grid.size - (row - 1) * columns).coerceIn(0, columns)

    /** The folder an app is in, as its own tile's key. */
    fun folderHolding(appId: String): String? = grid.firstOrNull { it is GridNode.Folder && appId in it.apps }?.key

    /** Where Home starts: the first Dock icon, or the first in the grid when the Dock is empty. */
    val first: Slot? get() = if (dock.isNotEmpty()) Slot(0, 0) else if (grid.isNotEmpty()) Slot(1, 0) else null

    /**
     * Where a direction leads from [from], or null at an edge. Rows do not wrap. Going up or down aims for [column],
     * the last one chosen sideways, and settles for the end of a shorter row.
     */
    fun step(from: Slot, direction: TvKey, column: Int): Slot? = when (direction) {
        TvKey.Left -> if (from.column > 0) from.copy(column = from.column - 1) else null
        TvKey.Right -> if (from.column + 1 < width(from.row)) from.copy(column = from.column + 1) else null
        TvKey.Up -> rowNear(from.row - 1, column)
        TvKey.Down -> rowNear(from.row + 1, column)
        else -> null
    }

    private fun rowNear(row: Int, column: Int): Slot? {
        val width = if (row < 0) 0 else width(row)
        return if (width == 0) null else Slot(row, column.coerceIn(0, width - 1))
    }

    /** The tile that takes over when the one at [gone] disappears: whatever moved into its place, or the new last one. */
    fun nearest(gone: Slot): Slot? = when {
        gone.row == 0 && dock.isNotEmpty() -> Slot(0, gone.column.coerceAtMost(dock.lastIndex))
        grid.isEmpty() -> first
        gone.row == 0 -> Slot(1, gone.column.coerceAtMost(width(1) - 1))
        else -> ((gone.row - 1) * columns + gone.column).coerceIn(grid.indices).let { Slot(1 + it / columns, it % columns) }
    }

    companion object {
        val Empty = HomeMap(emptyList(), emptyList(), 5)

        fun of(layout: HomeLayout, apps: Map<String, AppInfo>, columns: Int): HomeMap {
            val fitted = layout.fitDock(columns)
            return HomeMap(
                dock = fitted.dock.filter { it in apps }.map { GridNode.App(it) },
                grid = fitted.grid.mapNotNull { node ->
                    when (node) {
                        is GridNode.App -> node.takeIf { it.id in apps }
                        is GridNode.Folder -> node.copy(apps = node.apps.filter { it in apps }).takeIf { it.apps.isNotEmpty() }
                    }
                },
                columns = columns,
            )
        }
    }
}

/** Going from 6 columns to 5 shows the Dock's last app at the front of the grid until the store has caught up. */
internal fun HomeLayout.fitDock(capacity: Int): HomeLayout =
    if (dock.size <= capacity) this else copy(dock = dock.take(capacity), grid = dock.drop(capacity).map { GridNode.App(it) } + grid)

/**
 * One press of a direction while carrying the tile [key]: it takes the next place and everything between flows round it.
 * Null at an edge, and for a folder that would have to enter the Dock.
 *
 * [displaced] is the app that dropped out of a full Dock when this one came in. It goes back when this one leaves, so
 * passing through the Dock leaves it as it was.
 */
internal fun HomeLayout.carry(key: String, direction: TvKey, column: Int, columns: Int, displaced: String?): HomeLayout? {
    val inDock = dock.indexOf(key)
    if (inDock >= 0) return when (direction) {
        TvKey.Left -> if (inDock > 0) placeInDock(key, inDock - 1, columns) else null
        TvKey.Right -> if (inDock < dock.lastIndex) placeInDock(key, inDock + 1, columns) else null
        TvKey.Down -> {
            val restored = if (displaced == null) this else placeInGrid(key, 0).placeInDock(displaced, columns, columns)
            restored.placeInGrid(key, column)
        }
        else -> null
    }
    val index = grid.indexOfFirst { it.key == key }
    if (index < 0) return null
    val lastRowStart = grid.lastIndex / columns * columns
    return when (direction) {
        TvKey.Left -> if (index % columns > 0) moveNode(key, index - 1) else null
        TvKey.Right -> if (index % columns < columns - 1 && index < grid.lastIndex) moveNode(key, index + 1) else null
        TvKey.Down -> if (index < lastRowStart) moveNode(key, minOf((index / columns + 1) * columns + column, grid.lastIndex)) else null
        TvKey.Up -> when {
            index >= columns -> moveNode(key, (index / columns - 1) * columns + column)
            grid[index] is GridNode.App -> placeInDock(key, column, columns)
            else -> null
        }
        else -> null
    }
}
