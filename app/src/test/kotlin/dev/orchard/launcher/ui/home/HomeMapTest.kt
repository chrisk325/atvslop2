package dev.orchard.launcher.ui.home

import dev.orchard.launcher.design.IconGrid
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where directions lead, and how icons make way, on plain letters. */
class HomeMapTest {
    private fun layout(dock: String, grid: String) = HomeLayout(dock.map { "$it" }, grid.map { if (it.isUpperCase()) folder(it) else GridNode.App("$it") })
    private fun folder(name: Char) = GridNode.Folder("$name", "$name", listOf("in$name"))
    private fun map(dock: String, grid: String, columns: Int = 5) = layout(dock, grid).let { HomeMap(it.dock.map { id -> GridNode.App(id) }, it.grid, columns) }
    private fun HomeLayout.text() = dock.joinToString("") + "|" + grid.joinToString("") { if (it is GridNode.Folder) it.folderId else it.key }
    private fun HomeLayout.carry(key: String, vararg moves: TvKey, column: Int, displaced: String? = null) =
        moves.fold(this) { at, move -> at.carry(key, move, column, 5, displaced)!! }

    @Test fun rowsDoNotWrap() {
        val map = map("abcde", "fghijkl")
        assertEquals(Slot(0, 1), map.step(Slot(0, 0), TvKey.Right, 0))
        assertNull(map.step(Slot(0, 0), TvKey.Left, 0))
        assertNull(map.step(Slot(0, 4), TvKey.Right, 4))
        assertNull(map.step(Slot(2, 1), TvKey.Right, 1))
        assertNull(map.step(Slot(2, 0), TvKey.Down, 0))
        assertNull(map.step(Slot(0, 0), TvKey.Up, 0))
    }

    @Test fun columnIsRememberedThroughShortRows() {
        val map = map("ab", "fghijkl")
        assertEquals(Slot(0, 1), map.step(Slot(1, 4), TvKey.Up, 4))
        assertEquals(Slot(1, 4), map.step(Slot(0, 1), TvKey.Down, 4))
        assertEquals(Slot(2, 1), map.step(Slot(1, 4), TvKey.Down, 4))
        assertEquals(Slot(1, 4), map.step(Slot(2, 1), TvKey.Up, 4))
    }

    @Test fun emptyDockIsNoPlaceToBe() {
        val map = map("", "fgh")
        assertEquals(Slot(1, 0), map.first)
        assertNull(map.step(Slot(1, 2), TvKey.Up, 2))
        assertNull(map("", "").first)
    }

    @Test fun focusFallsOnTheNearestTile() {
        assertEquals(Slot(1, 2), map("abcde", "fghij").nearest(Slot(1, 2)))
        assertEquals(Slot(1, 4), map("abcde", "fghij").nearest(Slot(2, 0)))
        assertEquals(Slot(0, 3), map("abcd", "fghij").nearest(Slot(0, 4)))
        assertEquals(Slot(1, 2), map("", "fgh").nearest(Slot(0, 4)))
        assertEquals(Slot(0, 0), map("a", "").nearest(Slot(1, 3)))
        assertNull(map("", "").nearest(Slot(1, 3)))
    }

    @Test fun carryingPushesOthersAlongTheGrid() {
        val start = layout("abcde", "fghijklm")
        assertEquals("abcde|gfhijklm", start.carry("f", TvKey.Right, column = 0).text())
        assertEquals("abcde|fgiklhmj".length, start.carry("h", TvKey.Down, column = 2).text().length)
        assertEquals("abcde|fgijklmh", start.carry("h", TvKey.Down, column = 2).text())
        // Row wraps: j leaves the end of the first row and k steps up into it.
        assertEquals("abcde|fghiklmj", start.carry("j", TvKey.Down, column = 4).text())
        assertEquals("abcde|fmghijkl", start.carry("m", TvKey.Up, column = 1).text())
        assertNull(start.carry("j", TvKey.Right, 4, 5, null))
        assertNull(start.carry("m", TvKey.Right, 2, 5, null))
        assertNull(start.carry("k", TvKey.Down, 0, 5, null))
    }

    @Test fun carryingIntoTheDock() {
        assertEquals("agb|fhi", layout("ab", "fghi").carry("g", TvKey.Up, column = 1).text())
        // Beyond the end of a short Dock it joins at the end.
        assertEquals("abi|fgh", layout("ab", "fghi").carry("i", TvKey.Up, column = 3).text())
        // A full Dock spills its last app into the grid.
        assertEquals("agbcd|efhi", layout("abcde", "fghi").carry("g", TvKey.Up, column = 1).text())
        // Folders stay in the grid.
        assertNull(layout("ab", "fGh").carry("folder:G", TvKey.Up, 1, 5, null))
        assertEquals("b|fagh", layout("ab", "fgh").carry("a", TvKey.Down, column = 1).text())
        assertEquals("ba|fgh", layout("ab", "fgh").carry("a", TvKey.Right, column = 0).text())
    }

    @Test fun passingThroughAFullDockLeavesItAsItWas() {
        val inside = layout("abcde", "fghi").carry("g", TvKey.Up, column = 1)
        assertEquals("abcde|fghi", inside.carry("g", TvKey.Down, column = 1, displaced = "e").text())
    }

    @Test fun narrowerGridShowsTheDocksLastAppFirst() {
        assertEquals("abcde|xfg", layout("abcdex", "fg").fitDock(5).text())
    }

    @Test fun pageScroll() {
        for (columns in 5..6) {
            val g = HomeGeometry(IconGrid(columns))
            val h = g.icons.iconHeight
            assertEquals(0f, g.scrollFor(0, 20, hasDock = true, editing = false))
            // A row in the middle is centred.
            assertEquals(540f, g.iconTop(5, true) + h / 2 - g.scrollFor(5, 20, true, false))
            // The last name ends at the safe area.
            assertEquals(1020f, g.iconTop(20, true) + h + HomeGeometry.LABEL_DROP - g.scrollFor(20, 20, true, false))
            // However few rows there are, the Top Shelf gets out of the way.
            assertEquals(g.firstScroll(true), g.scrollFor(1, 1, true, false))
            assertEquals(g.firstScroll(true), g.scrollFor(0, 1, true, true))
            // The first row peeks in, and a focused Dock icon's name stays inside the pane.
            assertTrue(g.iconTop(1, true) in 1030f..1060f)
            assertTrue(g.iconTop(0, true) + h + HomeGeometry.LABEL_DROP <= g.dockTop + g.dockHeight - 10f)
            // Without a Dock the grid takes its place at the top of the page.
            assertEquals(0f, g.scrollFor(1, 3, hasDock = false, editing = false))
            assertEquals(g.iconTop(0, true), g.iconTop(1, false))
        }
    }
}
