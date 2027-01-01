package dev.orchard.launcher.ui.prism

import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.model.BarEntry
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.BarSide
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRow
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.model.TopBar
import dev.orchard.launcher.model.carry
import dev.orchard.launcher.model.hide
import dev.orchard.launcher.model.place
import dev.orchard.launcher.model.sideOf
import dev.orchard.launcher.model.tidy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PrismTest {
    private val apps = FakeWorld.catalogue.associateBy { it.id }
    private val layout = FakeWorld().layout.layout.value!!

    private fun title(id: String, app: String, at: Long = 0) = ShelfItem(id, app, id, watchedAt = at)
    private fun shelf(app: String, vararg rows: ShelfRow) = app to ShelfContent(app, rows.toList())
    private fun resume(vararg items: ShelfItem) = ShelfRow("continue", "Continue Watching", ShelfRowKind.ContinueWatching, items.toList())
    private fun channel(id: String, name: String, vararg items: ShelfItem) = ShelfRow(id, name, ShelfRowKind.Channel, items.toList())

    @Test fun `what was watched last comes first, whichever app it is in`() {
        val nuvio = FakeWorld.NUVIO
        val plex = "com.plexapp.android"
        val feed = FeedBuilder.build(
            mapOf(shelf(nuvio, resume(title("a", nuvio, 10), title("b", nuvio, 30))), shelf(plex, resume(title("c", plex, 20), title("d", plex)))), layout, apps,
        )
        assertEquals(listOf(FeedBuilder.RESUME), feed.map { it.key })
        assertEquals(listOf("b", "c", "a", "d"), feed.single().items.map { it.id })
    }

    @Test fun `a row two YouTube players share is shown once, for the one that comes first`() {
        val tizen = FakeWorld.YOUTUBE
        val smart = "org.videolan.vlc"
        val videos = arrayOf(title("v1", tizen), title("v2", tizen))
        val feed = FeedBuilder.build(mapOf(shelf(smart, channel("channel:1", "Recommended", *videos)), shelf(tizen, channel("channel:1", "Recommended", *videos))), layout, apps)
        assertEquals(tizen, feed.single().app!!.packageName)
    }

    @Test fun `hidden apps stay out of the feed`() {
        val nuvio = FakeWorld.NUVIO
        val shelves = mapOf(shelf(nuvio, resume(title("a", nuvio)), channel("channel:1", "Trending", title("t", nuvio))))
        assertEquals(2, FeedBuilder.build(shelves, layout, apps).size)
        assertTrue(FeedBuilder.build(shelves, layout.hide(FakeWorld.id(nuvio)), apps).isEmpty())
    }

    @Test fun `things on the bar can be carried past each other and from side to side`() {
        val bar = listOf(BarEntry(BarItem.Search, BarSide.Left), BarEntry(BarItem.Recents, BarSide.Left), BarEntry(BarItem.Clock, BarSide.Right))
        val swapped = bar.carry(BarItem.Search, 1)
        assertEquals(listOf(BarItem.Recents, BarItem.Search, BarItem.Clock), swapped.map { it.item })
        val centred = swapped.carry(BarItem.Search, 1)
        assertEquals(BarSide.Center, centred.sideOf(BarItem.Search))
        val right = centred.carry(BarItem.Search, 1)
        assertEquals(listOf(BarItem.Recents, BarItem.Search, BarItem.Clock), right.map { it.item })
        assertEquals(BarSide.Right, right.sideOf(BarItem.Search))
        var end = right.carry(BarItem.Search, 1)
        assertEquals(BarItem.Search, end.last().item)
        assertEquals("nothing lies beyond the edge", end, end.carry(BarItem.Search, 1))
        // And all the way back to where it was.
        repeat(5) { end = end.carry(BarItem.Search, -1) }
        assertEquals(bar, end)
    }

    @Test fun `the bar holds each thing once, in the order of its sides`() {
        assertEquals(TopBar.Default, TopBar.Default.tidy())
        val bar = TopBar.Default.place(BarItem.Sleep, BarSide.Left).place(BarItem.Clock, null)
        assertEquals(BarSide.Left, bar.sideOf(BarItem.Sleep))
        assertNull(bar.sideOf(BarItem.Clock))
        assertEquals(bar, (bar + bar).tidy())
    }
}
