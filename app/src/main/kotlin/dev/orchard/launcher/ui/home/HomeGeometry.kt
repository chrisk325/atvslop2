package dev.orchard.launcher.ui.home

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import dev.orchard.launcher.design.IconGrid
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.ui.shelf.ShelfMetrics

/**
 * Where things sit on Home, in canvas points with the page scrolled to the top. The page is one column: the Dock's
 * pane, then the grid, whose first row just peeks in at the bottom of the screen.
 */
@Immutable
internal class HomeGeometry(val icons: IconGrid, private val sheet: Boolean = false) {
    /** The focused icon's name sits inside the pane, so there is more room below the icons than above. */
    val dockHeight: Float = DOCK_PAD_TOP + icons.iconHeight + LABEL_DROP + DOCK_PAD_BOTTOM
    val dockTop: Float = if (sheet) SHEET_TOP else ShelfMetrics.DockTop
    val dockBottom: Float = dockTop + dockHeight

    /**
     * Top of the icons in [row]. While no name is showing in the Dock its icons sit centred in the pane.
     * Without a Dock the grid starts in its place.
     */
    fun iconTop(row: Int, hasDock: Boolean, dockFocused: Boolean = true): Float = when {
        row > 0 -> (if (hasDock) if (sheet) dockBottom + SHEET_GAP else GRID_TOP else dockTop + DOCK_PAD_TOP) + (row - 1) * icons.rowPitch
        dockFocused || sheet -> dockTop + DOCK_PAD_TOP
        else -> dockTop + (dockHeight - icons.iconHeight) / 2f
    }

    fun place(slot: Slot, hasDock: Boolean, dockFocused: Boolean) = Offset(icons.x(slot.column), iconTop(slot.row, hasDock, dockFocused))

    /** How far the page scrolls when focus first leaves the top row. The Top Shelf is out of the way by then. */
    fun firstScroll(hasDock: Boolean): Float = centred(if (hasDock) 1 else 2, hasDock)

    /**
     * The page scroll that belongs to focus in [row]: the top row rests under the Top Shelf, others are centred, and the
     * last ones stop where the page ends. While [editing], the Dock scrolls up too, to have the grid in view below it.
     */
    fun scrollFor(row: Int, gridRows: Int, hasDock: Boolean, editing: Boolean): Float {
        val top = if (hasDock) 0 else 1
        // The sheet has all of it in view at the top, and moves only once focus would leave the middle.
        if (sheet) {
            val end = iconTop(gridRows.coerceAtLeast(1), hasDock) + icons.iconHeight + LABEL_DROP + (if (editing) HINT_CLEARANCE else Tv.SafeY.value) - Tv.CanvasHeight
            val to = centred(row, hasDock).coerceIn(0f, maxOf(end, 0f))
            // A few points would only cut the top bar in half.
            return if (row <= top || to < BAR_ROOM) 0f else to
        }
        if (row <= top && !editing) return 0f
        val end = iconTop(gridRows.coerceAtLeast(1), hasDock) + icons.iconHeight + LABEL_DROP +
            (if (editing) HINT_CLEARANCE else Tv.SafeY.value) - Tv.CanvasHeight
        val first = firstScroll(hasDock)
        return if (row <= top) first else centred(row, hasDock).coerceAtMost(maxOf(end, first))
    }

    private fun centred(row: Int, hasDock: Boolean) = iconTop(row, hasDock) + icons.iconHeight / 2f - Tv.CanvasHeight / 2f

    companion object {
        const val PANE_LEFT = 40f
        const val PANE_WIDTH = Tv.CanvasWidth - 2 * PANE_LEFT
        const val PANE_RADIUS = 56f

        /** The first grid row, just peeking in below the Dock at rest whatever the size of the icons. */
        private const val GRID_TOP = 1036f

        /** The sheet: its heading is above this, and another one between the Dock and the grid. */
        const val SHEET_TOP = 158f
        const val SHEET_GAP = 76f

        private const val BAR_ROOM = 110f

        /** From an icon's bottom edge to the bottom of its name, as FocusTile places it. */
        const val LABEL_DROP = 58f
        private const val DOCK_PAD_TOP = 36f
        private const val DOCK_PAD_BOTTOM = 14f

        /** Keeps the last row's names above the hint bar in edit mode. */
        private const val HINT_CLEARANCE = 128f
    }
}
