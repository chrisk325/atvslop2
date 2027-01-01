package dev.orchard.launcher.film

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.fake.FakeWorld
import dev.orchard.launcher.input.TvKey.*
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.NowPlaying
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * One 60 fps clip per animation, straight from the real UI. One class per clip so Gradle can film several at once:
 *
 *     ./gradlew :app:testDebugUnitTest --tests '*Reel*' -Pfilms=true
 */
@RunWith(RobolectricTestRunner::class)
abstract class Reel(private val clip: String, private val world: FakeWorld = FakeWorld()) {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Runs before the camera rolls. */
    open fun Film.prepare() = run(1500)
    abstract fun Film.scene()

    @Test fun film() {
        assumeTrue(System.getProperty("films") == "true")
        with(Film(rule, world)) {
            start()
            prepare()
            record(clip)
            scene()
            cut()
        }
    }
}

class ReelDock : Reel("01-dock-and-top-shelf") {
    override fun Film.prepare() = Unit
    override fun Film.scene() {
        run(1900)
        repeat(4) { press(Right, 900) }
        run(500)
        repeat(4) { press(Left, 120) }
        run(1300)
    }
}

class ReelContinueWatching : Reel("02-continue-watching") {
    override fun Film.scene() {
        run(500)
        press(Up, 1300)
        press(Right, 1000); press(Right, 1000); press(Right, 1100)
        press(Down, 1300)
        press(Right, 1000); press(Right, 1000)
        press(Back, 1300)
    }
}

class ReelPlay : Reel("03-resume-a-show") {
    override fun Film.scene() {
        run(300)
        press(Up, 900); press(Right, 900)
        press(Select, 1500)
        ui { onPause() }
        run(300)
        ui { onResume() }
        run(1500)
    }
}

class ReelGrid : Reel("04-app-grid") {
    override fun Film.scene() {
        run(400)
        press(Down, 900); press(Right, 420); press(Right, 420); press(Down, 700); press(Left, 420); press(Down, 800)
        press(Right, 100); press(Right, 100); press(Up, 100); press(Up, 600)
        press(Back, 1300)
    }
}

class ReelLaunch : Reel("05-open-and-close-app") {
    override fun Film.scene() {
        run(300)
        press(Right, 800)
        press(Select, 1500)
        ui { onPause() }
        run(300)
        ui { onResume() }
        run(1300)
        press(Down, 800); press(Right, 500)
        press(Select, 1500)
        ui { onPause() }
        run(250)
        ui { onResume() }
        run(1300)
    }
}

class ReelContextMenu : Reel("06-long-press-menu") {
    override fun Film.scene() {
        run(300)
        press(Down, 800); press(Right, 500)
        hold(Select, 900)
        press(Down, 500); press(Down, 600)
        press(Select, 900)
        press(Down, 450); press(Down, 600)
        press(Back, 800)
        press(Back, 1000)
    }
}

class ReelEdit : Reel("07-rearrange-apps") {
    override fun Film.scene() {
        run(300)
        press(Down, 800); press(Right, 500)
        hold(Select, 700)
        press(Down, 400)
        press(Select, 1200)
        press(Right, 550); press(Right, 550); press(Down, 800); press(Left, 550)
        press(Up, 700); press(Up, 1000); press(Left, 600); press(Left, 800)
        press(Select, 900)
        press(Down, 800)
        press(Select, 600); hold(Select, 900); press(Select, 1500)
        press(Back, 1300)
    }
}

class ReelFolder : Reel("08-folders") {
    override fun Film.prepare() {
        run(1200)
        press(Down, 700); press(Down, 700); press(Right, 300); press(Right, 900)
    }
    override fun Film.scene() {
        run(400)
        press(Select, 1300)
        press(Right, 700); press(Right, 700)
        press(Back, 1200)
    }
}

class ReelSwitcher : Reel("09-app-switcher") {
    override fun Film.scene() {
        run(400)
        press(Back, 90); press(Back, 1300)
        press(Right, 700); press(Right, 700); press(Right, 900)
        press(Up, 1100)
        press(Left, 900)
        press(Select, 1500)
        ui { onPause() }
        run(200)
        ui { onResume() }
        run(1200)
    }
}

class ReelControlCenter : Reel("10-control-center", FakeWorld().apply {
    nowPlaying.nowPlaying.value = NowPlaying("com.spotify.tv.android", "Midnight Orchard", "Tidewave", null, true)
}) {
    override fun Film.scene() {
        run(400)
        hold(Back, 1200)
        press(Right, 550); press(Down, 600); press(Right, 600); press(Down, 700); press(Left, 600)
        press(Back, 1100)
    }
}

class ReelSettings : Reel("11-settings-and-dock-editor") {
    override fun Film.prepare() {
        run(1200)
        ui { home.focus(BuiltIn.Settings) }
        run(1200)
    }
    override fun Film.scene() {
        run(400)
        press(Select, 1400)
        press(Down, 550); press(Down, 550); press(Up, 450); press(Up, 700)
        press(Select, 1100)
        press(Select, 1200)
        press(Up, 700); press(Select, 600); press(Left, 500); press(Left, 500); press(Left, 700); press(Select, 800)
        press(Down, 500)
        repeat(7) { press(Down, 110) }
        run(500)
        press(Select, 1000)
        press(Up, 160); press(Up, 700)
        press(Select, 1200)
        press(Back, 900); press(Back, 900); press(Back, 1500)
    }
}

class ReelOnboarding : Reel("12-first-run", FakeWorld(LauncherSettings(look = Look.Classic, onboardingDone = false, screensaverMinutes = 0)).apply {
    shelf.hasAccess.value = false
}) {
    override fun Film.prepare() = Unit
    override fun Film.scene() {
        run(3000)
        press(Select, 1900)
        press(Down, 500); press(Select, 1900)
        press(Down, 400); press(Down, 500); press(Select, 4200)
        press(Select, 1800)
    }
}

class ReelScreensaver : Reel("13-screen-saver") {
    override fun Film.scene() {
        run(300)
        ui { open(Overlay.Screensaver) }
        run(11_000)
        press(Select, 1500)
    }
}
