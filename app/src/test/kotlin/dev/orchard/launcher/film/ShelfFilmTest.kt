package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRow
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.model.Sky
import dev.orchard.launcher.model.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

/** The Top Shelf at rest, opening, filling the screen and changing between titles. */
@RunWith(RobolectricTestRunner::class)
class ShelfFilmTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun film(world: FakeWorld = FakeWorld()) = Film(rule, world).apply { start() }

    /** One quick press on the remote. */
    private fun Film.move(key: TvKey, settle: Int = 1300): Boolean {
        var used = false
        ui { used = onKey(key, KeyPhase.Press); onKey(key, KeyPhase.Release) }
        run(settle)
        return used
    }

    /** Walks along the Dock to an app; [settle] is what passes after the last step. */
    private fun Film.highlight(pkg: String, settle: Int = 1300) {
        val dock = launcher.layout.dock
        val steps = dock.indexOf(FakeWorld.id(pkg)) - dock.indexOf(launcher.shelf.app?.id)
        repeat(abs(steps)) { move(if (steps > 0) TvKey.Right else TvKey.Left, if (it < abs(steps) - 1) 100 else 0) }
        run(settle)
    }

    private fun Film.enter(settle: Int = 1300) {
        move(TvKey.Up, settle)
    }

    private fun Film.exit(settle: Int = 1300) {
        ui { onKey(TvKey.Back, KeyPhase.Press); onKey(TvKey.Back, KeyPhase.Click); onKey(TvKey.Back, KeyPhase.Release) }
        run(settle)
    }

    /** A contact sheet: a still every [every] ms. */
    private fun Film.strip(name: String, count: Int, every: Int) = repeat(count) {
        still("$name-${'a' + it}")
        run(every)
    }

    @Test fun titlesOfTheHighlightedApp() {
        val film = film()
        film.highlight(FakeWorld.NUVIO)
        film.still("shelf-rest-nuvio")
        rule.onNodeWithText("Continue Watching").assertExists()
        rule.onNodeWithContentDescription("Northlight, S2 E4 · The Crossing, 18 min left").assertExists()

        film.highlight(FakeWorld.YOUTUBE, settle = 110)
        film.still("shelf-change-110ms")
        film.run(110)
        film.still("shelf-change-220ms")
        film.run(110)
        film.still("shelf-change-330ms")
        film.run(1200)
        film.still("shelf-rest-youtube")
        rule.onNodeWithText("Recommended").assertExists()
        rule.onNodeWithText("Continue Watching").assertDoesNotExist()

        film.highlight("com.netflix.ninja")
        film.still("shelf-rest-netflix")
        rule.onNodeWithText("Recommended").assertDoesNotExist()
        assertFalse(film.launcher.shelf.canEnter)
    }

    /** Logos over photographs, dark and bright, and an app whose icon only works as a whole. */
    @Test fun logosOnWallpapers() {
        val film = film()
        for ((id, app) in listOf("valley" to "com.netflix.ninja", "meadow" to "com.spotify.tv.android", "footprints" to "com.netflix.ninja", "earth" to "com.spotify.tv.android", "northern" to "com.netflix.ninja")) {
            film.world.settings.update { it.copy(wallpaper = id) }
            film.highlight(app, settle = 1800)
            film.still("logo-$id")
        }
    }

    @Test fun fillingTheScreen() {
        val film = film()
        film.highlight(FakeWorld.NUVIO)
        film.enter(settle = 170)
        film.still("shelf-open-half")
        film.run(1200)
        film.still("shelf-open")
        rule.onNodeWithText("Resume").assertExists()

        film.move(TvKey.Right, settle = 100)
        film.still("shelf-move-100ms")
        film.run(1200)
        film.move(TvKey.Right)
        film.still("shelf-redmesa")
        repeat(2) { film.move(TvKey.Right, settle = 130) }
        film.still("shelf-scrolling")
        film.run(1200)
        film.still("shelf-last-card")

        assertTrue(film.move(TvKey.Down, settle = 180))
        film.still("shelf-next-row-180ms")
        film.run(1200)
        film.move(TvKey.Right)
        film.still("shelf-next-row")
        rule.onNodeWithText("Play").assertExists()
        assertEquals("glacier", film.launcher.shelf.focusedCard?.item?.id)

        film.move(TvKey.Down, settle = 60)
        film.strip("shelf-close", count = 4, every = 70)
        film.run(1200)
        film.still("shelf-closed")
    }

    @Test fun offerToReadTitles() {
        val world = FakeWorld()
        world.shelf.hasAccess.value = false
        world.shelf.shelves.value = emptyMap()
        val film = film(world)
        film.highlight(FakeWorld.NUVIO)
        film.still("shelf-prompt")
        film.enter()
        film.still("shelf-prompt-focused")
        film.ui { shelf.onKey(TvKey.Select, KeyPhase.Click) }
        assertTrue("listings" in world.system.log)

        world.shelf.hasAccess.value = true
        world.shelf.shelves.value = FakeWorld().shelf.shelves.value
        film.run(1300)
        film.still("shelf-prompt-granted")
        rule.onNodeWithText("Resume").assertExists()
    }

    /** Posters, squares, long names, live channels and missing artwork in one row. */
    @Test fun mixedShapes() {
        fun item(id: String, title: String, aspect: ShelfAspect, sub: String? = null, art: String? = "art:$id", live: Boolean = false, progress: Float? = null) =
            ShelfItem(id, FakeWorld.NUVIO, title, sub, artUri = art, aspect = aspect, isLive = live, progress = progress)
        val world = FakeWorld()
        world.shelf.shelves.value = mapOf(
            FakeWorld.NUVIO to ShelfContent(FakeWorld.NUVIO, listOf(ShelfRow("mix", "New on Nuvio", ShelfRowKind.Channel, listOf(
                item("orchardfilm", "The Orchard", ShelfAspect.Wide, "2022"),
                item("lanterns", "Paper Lanterns", ShelfAspect.Poster, "2023"),
                item("orbit", "Low Orbit and the Long Way Home", ShelfAspect.Poster),
                item("yt-synth", "Ambient Mix for Late Work", ShelfAspect.Square, "Tidewave"),
                item("glacier", "A Very Long Programme Title That Cannot Possibly Fit on One Line", ShelfAspect.Wide, "Channel 4", live = true),
                item("none", "No Artwork at All", ShelfAspect.Wide, "2021", art = null),
            )))),
        )
        val film = film(world)
        film.highlight(FakeWorld.NUVIO)
        film.still("shelf-mixed")
        film.enter()
        film.still("shelf-mixed-open")
        repeat(4) { film.move(TvKey.Right, settle = 300) }
        film.run(1000)
        film.still("shelf-mixed-live")
        rule.onNodeWithText("Watch Live").assertExists()
        assertTrue(film.move(TvKey.Right))
        film.still("shelf-mixed-end")
        assertEquals("none", film.launcher.shelf.focusedCard?.item?.id)
    }

    /** Several quick steps along the Dock and along a row: nothing piles up, and what is in between never shows. */
    @Test fun movingQuickly() {
        val film = film()
        film.run(1300)
        repeat(4) { film.move(TvKey.Right, 90); film.still("quick-dock-${'a' + it}") }
        film.run(1200)
        repeat(4) { film.move(TvKey.Left, 90); film.still("quick-dock-${'e' + it}") }
        film.strip("quick-dock-stop", count = 4, every = 110)
        film.run(1200)

        film.enter(settle = 60)
        film.strip("quick-open", count = 6, every = 70)
        film.exit(settle = 60)
        film.strip("quick-close", count = 6, every = 70)
        film.run(1200)
        film.enter(settle = 150)
        film.exit(settle = 120)
        film.still("quick-open-undone-a")
        film.enter(settle = 200)
        film.still("quick-open-undone-b")
        film.run(1200)

        repeat(4) { film.move(TvKey.Right, 90); film.still("quick-row-${'a' + it}") }
        film.strip("quick-row-stop", count = 4, every = 120)
        film.run(1200)
        film.move(TvKey.Down, 60)
        film.strip("quick-rows", count = 6, every = 70)
        film.move(TvKey.Up, 90)
        film.move(TvKey.Down, 90)
        film.strip("quick-rows-again", count = 2, every = 200)
        assertEquals(1, film.launcher.shelf.heroes.slots.count { it.stay.value == 1f })
    }

    @Test fun artworkThatArrivesLate() {
        val world = FakeWorld()
        world.artwork.latency = 1_400
        val film = film(world)
        film.run(300)
        film.strip("late-boot", count = 4, every = 400)
        film.run(2000)
        film.highlight(FakeWorld.YOUTUBE, settle = 300)
        film.strip("late-dock", count = 4, every = 400)
        film.run(2000)
        film.enter()
        film.move(TvKey.Right, 300)
        film.strip("late-title", count = 4, every = 400)
    }

    /** Snow, sky and sunlit fruit behind white text, with the longest names an app might send. */
    @Test fun longNamesOnBrightArtwork() {
        val world = FakeWorld()
        val about = "Four siblings come home for one last harvest and find that the orchard, the house and the debts have been left to " +
            "somebody none of them has ever heard of, who arrives on the evening train with a suitcase full of letters and no intention of leaving."
        fun item(id: String, title: String, sub: String, meta: String) =
            ShelfItem(id, FakeWorld.NUVIO, title, sub, about, meta, "art:$id", ShelfAspect.Wide, 0.4f, "1 h 12 min left")
        world.shelf.shelves.value = mapOf(
            FakeWorld.NUVIO to ShelfContent(FakeWorld.NUVIO, listOf(ShelfRow("cw", "Continue Watching", ShelfRowKind.ContinueWatching, listOf(
                item(
                    "orchardfilm", "The Unexpected Inheritance of the Four Children of Anselm Whitlock-Harrington",
                    "S12 E104 · In Which the Evening Train Is Late Once More and Nobody Minds", "Family · 2022 · 1 h 41 min",
                ),
                item("glacier", "Under the Glacier: Three Winters", "S1 E1 · Ice", "Documentary · 2024"),
                item("redmesa", "Donaudampfschifffahrtsgesellschaftskapitän", "S1 E2", "Drama · 2020"),
            )))),
        )
        val film = film(world)
        film.run(1500)
        film.still("bright-rest")
        film.enter()
        film.still("bright-open-a")
        film.move(TvKey.Right)
        film.still("bright-open-b")
        film.move(TvKey.Right)
        film.still("bright-open-c")
    }

    @Test fun dismissingTheFocusedTitle() {
        val world = FakeWorld()
        val film = film(world)
        film.highlight(FakeWorld.NUVIO)
        film.enter()
        film.move(TvKey.Right)
        film.ui { services.shelf.dismiss(shelf.focusedCard!!.item) }
        film.run(160)
        film.still("shelf-dismiss-160ms")
        film.run(1200)
        film.still("shelf-dismissed")
        assertEquals("redmesa", film.launcher.shelf.focusedCard?.item?.id)
    }

    /** Animations must run in the draw phase alone: many frames, a handful of recompositions. */
    @Test fun movingDoesNotRecomposeEveryFrame() {
        val film = film()
        fun recompositions(block: () -> Unit): Long {
            fun total() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
            val before = total()
            block()
            return total() - before
        }
        film.highlight(FakeWorld.NUVIO)
        val opening = recompositions { film.enter(settle = 1600) }
        assertTrue("opening took $opening recompositions in 100 frames", opening <= 14)
        val moving = recompositions { film.move(TvKey.Right, settle = 1600) }
        assertTrue("a move took $moving recompositions in 100 frames", moving <= 8)
        val changing = recompositions { film.highlight(FakeWorld.YOUTUBE, settle = 1600) }
        assertTrue("another app took $changing recompositions in 100 frames", changing <= 16)
        println("recompositions per 100 frames: opening $opening, moving $moving, another app $changing")
    }

    @Test fun weatherAcrossFromTheClock() {
        val world = FakeWorld()
        val film = film(world)
        film.run(500)
        rule.onNodeWithText("Rain").assertDoesNotExist()
        for (sky in Sky.entries) for (night in listOf(false, true)) {
            if (night && sky != Sky.Clear && sky != Sky.PartlyCloudy) continue
            val weather = Weather(sky, night, 21.4f, "San Francisco")
            film.ui { world.weather.weather.value = weather }
            film.run(500)
            rule.onNodeWithText(weather.title).assertExists()
            film.still("weather-$sky" + if (night) "-night" else "")
        }
        rule.onNodeWithText("San Francisco").assertExists()
        film.ui { world.settings.update { it.copy(showWeather = false) } }
        film.run(300)
        rule.onNodeWithText("San Francisco").assertDoesNotExist()
        rule.onNodeWithText("9:41").assertExists()
    }

    @Test fun offline() {
        val world = FakeWorld()
        world.system.network = NetworkState.Offline
        val film = film(world)
        film.highlight("com.spotify.tv.android")
        film.still("shelf-offline")
        rule.onNodeWithContentDescription("No Internet connection").assertExists()
        rule.onNodeWithText("9:41").assertExists()
    }

    @Test fun theShelfInMotion() {
        assumeTrue(System.getProperty("films") == "true")
        val film = film()
        film.highlight(FakeWorld.NUVIO)
        film.record("top-shelf")
        film.run(500)
        film.highlight(FakeWorld.YOUTUBE, settle = 1200)
        film.highlight(FakeWorld.NUVIO, settle = 1000)
        film.enter(settle = 1300)
        repeat(3) { film.move(TvKey.Right, settle = 900) }
        film.move(TvKey.Down, settle = 1200)
        film.move(TvKey.Right, settle = 900)
        film.exit(settle = 1200)
        film.cut()
    }
}
