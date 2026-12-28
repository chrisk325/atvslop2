package dev.orchard.launcher.model

import dev.orchard.launcher.model.GridNode.App
import dev.orchard.launcher.model.GridNode.Folder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HomeLayoutOpsTest {
    private val layout = HomeLayout(
        dock = listOf("a", "b", "c"),
        grid = listOf(App("d"), Folder("f", "Games", listOf("e", "g")), App("h"), App("i")),
        hidden = setOf("z"),
    )

    private fun HomeLayout.places(): List<String> = dock + grid.flatMap { if (it is Folder) it.apps else listOf(it.key) } + hidden

    @Test fun `a full dock pushes its last app to the front of the grid`() {
        val next = layout.placeInDock("h", 0, capacity = 3)
        assertEquals(listOf("h", "a", "b"), next.dock)
        assertEquals(listOf("c", "d", "folder:f", "i"), next.grid.map { it.key })
    }

    @Test fun `an app dropped past the end of a full dock takes the last place`() {
        val next = layout.placeInDock("h", 3, capacity = 3)
        assertEquals(listOf("a", "b", "h"), next.dock)
        assertEquals("c", next.grid.first().key)
    }

    @Test fun `reordering inside a full dock spills nothing`() {
        assertEquals(listOf("b", "c", "a"), layout.placeInDock("a", 2, 3).dock)
        assertEquals(listOf("c", "a", "b"), layout.placeInDock("c", 0, 3).dock)
        assertEquals(layout.grid, layout.placeInDock("c", 0, 3).grid)
    }

    @Test fun `edits that change nothing return the same instance`() {
        assertSame(layout, layout.placeInDock("b", 1, 3))
        assertSame(layout, layout.placeInDock("c", 9, 3))
        assertSame(layout, layout.placeInGrid("d", 0))
        assertSame(layout, layout.placeInGrid("i", 99))
        assertSame(layout, layout.moveNode("h", 2))
        assertSame(layout, layout.moveNode("nobody", 0))
        assertSame(layout, layout.addToFolder("f", "g"))
        assertSame(layout, layout.addToFolder("missing", "a"))
        assertSame(layout, layout.renameFolder("f", "Games"))
        assertSame(layout, layout.hide("z"))
        assertSame(layout, layout.unhide("a"))
        assertSame(layout, layout.moveOutOfFolder("a"))
        assertSame(layout, layout.createFolder("n", "New", "d", "d"))
        assertSame(layout, layout.createFolder("n", "New", "a", "d"))
        assertSame(layout, layout.reconcile(layout.places(), 3))
        assertSame(layout, layout.withNew(layout.places()))
        assertSame(layout, layout.followRenames(layout.places()))
        assertNotSame(layout, layout.moveNode("h", 0))
    }

    @Test fun `grid moves land at the index asked for`() {
        assertEquals(listOf("folder:f", "h", "d", "i"), layout.moveNode("d", 2).grid.map { it.key })
        assertEquals(listOf("i", "d", "folder:f", "h"), layout.moveNode("i", 0).grid.map { it.key })
        assertEquals(listOf("d", "a", "folder:f", "h", "i"), layout.placeInGrid("a", 1).grid.map { it.key })
    }

    @Test fun `folders appear where their first app was and vanish with their last`() {
        val made = layout.createFolder("n", "New", targetId = "h", id = "a")
        assertEquals(Folder("n", "New", listOf("h", "a")), made.grid[2])
        assertEquals(listOf("b", "c"), made.dock)

        val alone = layout.placeInDock("e", 0, 6)
        assertEquals(listOf("g"), alone.folder("f")!!.apps)
        assertEquals(null, alone.hide("g").folder("f"))
        assertEquals(alone, alone.addToFolder("f", "g"))

        val wrapped = layout.wrapInFolder("n", "New", "h")
        assertEquals(Folder("n", "New", listOf("h")), wrapped.grid[2])
        assertEquals("h", wrapped.moveOutOfFolder("h").grid[2].key)
        assertEquals(listOf("d", "folder:f", "e", "h", "i"), layout.moveOutOfFolder("e").grid.map { it.key })
    }

    @Test fun `hiding and showing again keeps the app`() {
        val hidden = layout.hide("a")
        assertTrue("a" in hidden.hidden && !hidden.isInDock("a"))
        assertEquals("a", hidden.unhide("a").grid.last().key)
    }

    @Test fun `reconcile drops what is gone, adds what is new and trims the dock`() {
        val next = layout.reconcile(listOf("new", "a", "b", "c", "d", "h", "z", "new"), dockCapacity = 2)
        assertEquals(listOf("a", "b"), next.dock)
        assertEquals(listOf("c", "d", "h", "new"), next.grid.map { it.key })
        assertEquals(setOf("z"), next.hidden)
    }

    @Test fun `reconcile repairs an app listed twice`() {
        val broken = HomeLayout(listOf("a", "a"), listOf(App("a"), App("b"), Folder("f", "F", listOf("b"))), setOf("b"))
        val fixed = broken.reconcile(listOf("a", "b"), 5)
        assertEquals(HomeLayout(listOf("a"), listOf(App("b"))), fixed)
    }

    @Test fun `an app that switches to another icon keeps its place`() {
        val before = HomeLayout(listOf("nuvio/.Default", "b/.M"), listOf(Folder("f", "F", listOf("c/.One"))), setOf("d/.X"))
        val after = before.followRenames(listOf("nuvio/.Emerald", "b/.M", "c/.Two", "d/.Y", "e/.New"))
        assertEquals(HomeLayout(listOf("nuvio/.Emerald", "b/.M"), listOf(Folder("f", "F", listOf("c/.Two"))), setOf("d/.Y")), after)
    }

    @Test fun `any sequence of edits leaves every app in exactly one place`() {
        val random = Random(7)
        val apps = (0 until 18).map { "app$it" }
        var now = HomeLayout().reconcile(apps, 5)
        repeat(6_000) { step ->
            val id = apps.random(random)
            val index = random.nextInt(-1, 22)
            val folder = now.grid.filterIsInstance<Folder>().randomOrNull(random)?.folderId ?: "none"
            now = when (random.nextInt(11)) {
                0, 1 -> now.placeInDock(id, index, 5)
                2 -> now.placeInGrid(id, index)
                3 -> now.moveNode(now.grid.randomOrNull(random)?.key ?: "", index)
                4 -> now.createFolder("n$step", "N", apps.random(random), id)
                5 -> now.wrapInFolder("w$step", "W", id)
                6 -> now.addToFolder(folder, id, index)
                7 -> now.moveOutOfFolder(id)
                8 -> now.hide(id)
                9 -> now.unhide(id)
                else -> now.renameFolder(folder, "R$step")
            }
            assertEquals("step $step", apps.sorted(), now.places().sorted())
            assertTrue(now.dock.size <= 5)
            assertTrue(now.grid.none { it is Folder && it.apps.isEmpty() })
            assertEquals(now.grid.size, now.grid.distinctBy { it.key }.size)
            assertEquals(now.places().toSet(), now.ids)
        }
    }
}
