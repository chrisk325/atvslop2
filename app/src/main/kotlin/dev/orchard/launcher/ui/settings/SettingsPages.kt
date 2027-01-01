package dev.orchard.launcher.ui.settings

import dev.orchard.launcher.BuildConfig
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.input.SpareButtons
import dev.orchard.launcher.model.Accent
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.BarSide
import dev.orchard.launcher.model.BarStyle
import dev.orchard.launcher.model.BlurAmount
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.OptimizerState
import dev.orchard.launcher.model.Place
import dev.orchard.launcher.model.SmartTubeState
import dev.orchard.launcher.model.sideOf
import dev.orchard.launcher.ui.settings.SettingsAction.Open
import dev.orchard.launcher.ui.settings.SettingsAction.Toggle
import java.util.Locale

/** What each Settings screen says and offers, given the current [SettingsFacts]. */
object SettingsPages {
    private const val PACKAGE = BuildConfig.APPLICATION_ID
    const val GRANT_TITLES = "adb shell pm grant $PACKAGE android.permission.READ_TV_LISTINGS"
    const val SET_HOME = "adb shell cmd package set-home-activity $PACKAGE/.MainActivity"
    const val ALLOW_RESTRICTED = "adb shell appops set $PACKAGE ACCESS_RESTRICTED_SETTINGS allow"
    private const val HOW_TO_ADB = "Turn on network debugging in Android's Developer Options, connect from a computer on the same network, then run this command."

    fun build(id: PageId, facts: SettingsFacts): SettingsPage = when (id) {
        PageId.Root -> root(facts)
        PageId.Interface -> looks(facts)
        PageId.TopBar -> topBar(facts)
        PageId.AccentColor -> accent(facts)
        PageId.HomeScreen -> homeScreen(facts)
        PageId.TopRow -> topRow(facts)
        PageId.IconSize -> iconSize(facts)
        PageId.HiddenApps -> hiddenApps(facts)
        PageId.ResetLayout -> resetLayout()
        PageId.ContinueWatching -> continueWatching(facts)
        PageId.Appearance -> appearance(facts)
        PageId.Wallpaper -> wallpaper(facts)
        PageId.BackgroundBlur -> backgroundBlur(facts)
        PageId.Weather -> weather(facts)
        PageId.DefaultLauncher -> defaultLauncher(facts)
        PageId.Remote -> remote(facts)
        PageId.SwitcherButton -> switcherButton(facts)
        PageId.ScreenSaver -> screenSaver(facts)
        PageId.Performance -> performance(facts)
        PageId.GlassQuality -> glassQuality(facts)
        PageId.About -> about(facts)
    }

    private fun onOff(on: Boolean) = if (on) "On" else "Off"

    private fun toggle(facts: SettingsFacts, flag: Flag, title: String, art: Art, detail: String) =
        SettingsRow(flag.name, title, art, detail, value = onOff(flag.get(facts.settings)), action = Toggle(flag))

    private fun root(facts: SettingsFacts) = SettingsPage(
        title = "Settings",
        sections = listOf(
            SettingsSection(listOfNotNull(
                SettingsRow(
                    "interface", "Interface", Art.Screen(facts.settings.look),
                    "Two home screens, one set of apps. Switch between them whenever you like; your Dock, folders and settings stay.",
                    value = facts.settings.look.name, action = Open(PageId.Interface),
                ),
                SettingsRow(
                    "topbar", "Top Bar", Art.Plate(Glyph.TopBar, PlateColor.Indigo),
                    "Choose what stands on the bar at the top, and on which side.",
                    value = "${facts.settings.topBar.size} Items", action = Open(PageId.TopBar),
                ).takeIf { facts.settings.prism },
            )),
            SettingsSection(listOf(
                SettingsRow(
                    "home", "Home Screen", Art.Plate(Glyph.Dock, PlateColor.Blue),
                    "Choose the apps in the top row, and change their order and size.",
                    action = Open(PageId.HomeScreen),
                ),
                SettingsRow(
                    "hidden", "Hide Apps", Art.Plate(Glyph.Hidden, PlateColor.Graphite),
                    "Keep apps you rarely use off the Home Screen. They stay installed, and you can bring them back here.",
                    value = if (facts.layout.hidden.isEmpty()) "None Hidden" else "${facts.layout.hidden.size} Hidden", action = Open(PageId.HiddenApps),
                ),
                SettingsRow(
                    "watching", "Continue Watching", Art.Plate(Glyph.PlayCard, PlateColor.Orange),
                    "Highlight an app in the top row to pick up right where you left off, without opening it first.",
                    action = Open(PageId.ContinueWatching),
                ),
                SettingsRow(
                    "appearance", "Appearance", Art.Plate(Glyph.Appearance, PlateColor.Teal),
                    "Pick a wallpaper and decide how Orchard looks, moves and sounds.",
                    action = Open(PageId.Appearance),
                ),
            )),
            SettingsSection(listOf(
                SettingsRow(
                    "default", "Default Launcher", Art.Plate(Glyph.HouseCheck, PlateColor.Green),
                    "Make Orchard the first thing you see when your TV turns on and whenever you press the Home button.",
                    value = if (facts.isDefault) "Orchard" else "Off", action = Open(PageId.DefaultLauncher),
                ),
                SettingsRow(
                    "remote", "Remotes and Buttons", Art.Plate(Glyph.Remote, PlateColor.Graphite),
                    "Learn the shortcuts that get you around faster.",
                    action = Open(PageId.Remote),
                ),
                SettingsRow(
                    "saver", "Screen Saver", Art.Plate(Glyph.Moon, PlateColor.Night),
                    "Show slowly moving scenes while your TV is idle.",
                    value = minutes(facts.settings.screensaverMinutes, short = true), action = Open(PageId.ScreenSaver),
                ),
                SettingsRow(
                    "performance", "Performance", Art.Plate(Glyph.Gauge, PlateColor.Pink),
                    "Balance how rich the glass looks against how much work it is for your TV.",
                    action = Open(PageId.Performance),
                ),
            )),
            SettingsSection(listOf(
                SettingsRow(
                    "android", "Android Settings", Art.Plate(Glyph.Gear, PlateColor.Graphite),
                    "Network, picture, sound, accounts and everything else your TV keeps in Android's own settings.",
                    action = SettingsAction.AndroidSettings,
                ),
                SettingsRow(
                    "about", "About", Art.Plate(Glyph.Info, PlateColor.Blue),
                    "The version of Orchard, details about this TV, and licenses.",
                    action = Open(PageId.About),
                ),
            )),
        ),
    )

    private fun looks(facts: SettingsFacts) = SettingsPage(
        title = "Interface",
        sections = listOf(SettingsSection(listOf(
            SettingsRow(
                "Prism", "Prism", Art.Screen(Look.Prism),
                "A top bar you put together yourself, your apps in one line with their artwork filling the screen, and one feed of what you watch in every app.",
                checked = facts.settings.look == Look.Prism, action = SettingsAction.Wear(Look.Prism),
            ),
            SettingsRow(
                "Classic", "Classic", Art.Screen(Look.Classic),
                "Large icons, and above them what the highlighted app has for you.",
                checked = facts.settings.look == Look.Classic, action = SettingsAction.Wear(Look.Classic),
            ),
        ))),
        start = facts.settings.look.name,
    )

    private fun topBar(facts: SettingsFacts): SettingsPage {
        val bar = facts.settings.topBar
        val plate = Art.Plate(Glyph.TopBar, PlateColor.Indigo)
        val styles = BarStyle.entries
        val items = BarItem.entries.map { item ->
            val side = bar.sideOf(item)
            // Off, left, center, right, and round again.
            val next = if (side == null) BarSide.Left else BarSide.entries.getOrNull(side.ordinal + 1)
            SettingsRow(
                item.name, item.title, Art.Plate(glyphOf(item), if (side == null) PlateColor.Graphite else PlateColor.Indigo), "${item.about} Press Select to move it along: left, center, right, off.",
                value = side?.name ?: "Off", action = SettingsAction.OnBar(item, next),
            )
        }
        return SettingsPage("Top Bar", listOf(
            SettingsSection(listOf(
                SettingsRow(
                    "style", "Background", plate, "Glass under each side, glass across the whole screen, or none at all.",
                    value = facts.settings.barStyle.title, action = SettingsAction.BarBackground(styles[(facts.settings.barStyle.ordinal + 1) % styles.size]),
                ),
            )),
            SettingsSection(items, header = "On the Bar"),
            SettingsSection(listOf(
                SettingsRow(
                    "order", "Change the Order", plate,
                    "On the Home Screen, hold Select on anything on the bar and choose Move. Then carry it with Left and Right.",
                ),
                SettingsRow("resetbar", "Reset Top Bar", Art.Plate(Glyph.Reset, PlateColor.Red), "Back to what was on the bar at first.", action = SettingsAction.ResetBar),
            )),
        ))
    }

    private fun glyphOf(item: BarItem): Glyph = when (item) {
        BarItem.Home -> Glyph.House
        BarItem.AllApps -> Glyph.Arrange
        BarItem.Search -> Glyph.Search
        BarItem.Assistant -> Glyph.Sparkle
        BarItem.Recents -> Glyph.Layers
        BarItem.NowPlaying -> Glyph.PlayPause
        BarItem.Weather -> Glyph.Weather
        BarItem.Date -> Glyph.Document
        BarItem.Clock, BarItem.SleepTimer -> Glyph.Clock
        BarItem.Network -> Glyph.Shield
        BarItem.Bluetooth -> Glyph.Remote
        BarItem.Sound -> Glyph.Speaker
        BarItem.Display -> Glyph.Tv
        BarItem.Memory -> Glyph.Chip
        BarItem.Wallpaper -> Glyph.Photo
        BarItem.Screensaver, BarItem.Sleep -> Glyph.Moon
        BarItem.Control -> Glyph.Gauge
        BarItem.Settings -> Glyph.Gear
    }

    private fun accent(facts: SettingsFacts) = SettingsPage(
        title = "Accent Color",
        sections = listOf(SettingsSection(Accent.entries.map {
            SettingsRow(
                it.name, it.title, Art.Plate(Glyph.Ring, PlateColor.Indigo),
                if (it == Accent.Artwork) "The light around what you highlight takes its color from the picture behind it." else "The light around what you highlight, and progress bars.",
                checked = facts.settings.accent == it, action = SettingsAction.Light(it),
            )
        })),
        start = facts.settings.accent.name,
    )

    private val sizes = listOf(5 to "Large", 6 to "Standard", 7 to "Small", 8 to "Extra Small")

    private fun homeScreen(facts: SettingsFacts): SettingsPage {
        return SettingsPage(
            title = "Home Screen",
            sections = listOfNotNull(
                SettingsSection(listOf(
                    SettingsRow(
                        "toprow", "Top Row Apps", Art.Plate(Glyph.Dock, PlateColor.Blue),
                        "Choose up to ${facts.settings.perRow} apps for the top row and put them in order. Highlighting one shows what you can watch in it.",
                        value = "${facts.layout.dock.size} of ${facts.settings.perRow}", action = Open(PageId.TopRow),
                    ),
                    SettingsRow(
                        "order", "App Order", Art.Plate(Glyph.Arrange, PlateColor.Indigo),
                        "Go to the Home Screen with your apps ready to move. Pick one up with Select, move it with the arrows, and press Back when you're done.",
                        action = SettingsAction.ArrangeApps,
                    ),
                    SettingsRow(
                        "size", "Icon Size", Art.Home(facts.settings.perRow),
                        "How many icons fit in each row. The top row holds just as many.",
                        value = sizes.firstOrNull { it.first == facts.settings.columns }?.second, action = Open(PageId.IconSize),
                    ),
                )),
                SettingsSection(listOfNotNull(
                    toggle(
                        facts, Flag.DockRecents, "Show Recent Apps", Art.Plate(Glyph.Dock, PlateColor.Teal),
                        "The apps you used last follow your favorites at the top of the Home Screen.",
                    ).takeIf { facts.settings.prism },
                )).takeIf { it.rows.isNotEmpty() },
                SettingsSection(listOf(
                    SettingsRow(
                        "reset", "Reset Home Screen Layout", Art.Plate(Glyph.Reset, PlateColor.Red),
                        "Put every app back where it was when you first opened Orchard.",
                        action = Open(PageId.ResetLayout),
                    ),
                )),
            ),
        )
    }

    private fun topRow(facts: SettingsFacts): SettingsPage {
        val full = facts.layout.dock.size >= facts.settings.perRow
        val rows = facts.apps.filter { it.id !in facts.layout.hidden }.map { app ->
            val inDock = app.id in facts.layout.dock
            SettingsRow(
                app.id, app.label, Art.App(app.id),
                detail = when {
                    inDock -> "In the top row. Press Select to move it back among your other apps."
                    full -> "The top row holds ${facts.settings.perRow} apps and is full. Take one out to make room for ${app.label}."
                    else -> "Press Select to add ${app.label} to the top row."
                },
                checked = inDock, action = SettingsAction.ToggleDock(app.id),
            )
        }
        return SettingsPage("Top Row Apps", listOf(SettingsSection(rows)))
    }

    private fun iconSize(facts: SettingsFacts): SettingsPage {
        val rows = sizes.map { (columns, title) ->
            val fit = facts.settings.copy(columns = columns).perRow
            SettingsRow(
                "$columns", title, Art.Home(fit), "$fit icons in each row, and up to $fit apps in the top row.",
                checked = facts.settings.columns == columns, action = SettingsAction.Columns(columns),
            )
        }
        return SettingsPage("Icon Size", listOf(SettingsSection(rows)), start = "${facts.settings.columns}")
    }

    private fun hiddenApps(facts: SettingsFacts) = SettingsPage(
        title = "Hide Apps",
        sections = listOf(SettingsSection(
            // Hiding Settings could leave no way back to this very list.
            facts.apps.filter { it.id != BuiltIn.Settings }.map { app ->
                val hidden = app.id in facts.layout.hidden
                SettingsRow(
                    app.id, app.label, Art.App(app.id),
                    if (hidden) "Hidden. Press Select to put it back at the end of your Home Screen." else "Press Select to take ${app.label} off the Home Screen. It stays installed.",
                    value = if (hidden) "Hidden" else "Shown", action = SettingsAction.ToggleHidden(app.id),
                )
            }
        )),
    )

    private fun resetLayout(): SettingsPage {
        val art = Art.Plate(Glyph.Reset, PlateColor.Red)
        return SettingsPage(
            title = "Reset Home Screen Layout",
            sections = listOf(SettingsSection(listOf(
                SettingsRow(
                    "confirm", "Reset Layout", art,
                    "Folders are taken apart, hidden apps come back, and every app returns to where it was at first. Nothing is deleted.",
                    action = SettingsAction.ResetLayout, destructive = true,
                ),
                SettingsRow("cancel", "Cancel", art, "Leave the Home Screen as it is.", action = SettingsAction.GoBack),
            ))),
            start = "cancel",
        )
    }

    private fun continueWatching(facts: SettingsFacts): SettingsPage {
        val names = facts.apps.associate { it.packageName to it }
        val publishers = (facts.publishers + facts.settings.mutedShelves).mapNotNull(names::get).sortedBy { it.label.lowercase() }
        val access = SettingsRow(
            "access", if (facts.titlesAllowed) "Access to Titles" else "Allow Access", Art.Plate(Glyph.Shield, PlateColor.Green),
            if (facts.titlesAllowed) "Orchard can read the titles that your apps share with this TV. They never leave this device."
            else "Your apps share what you are watching with this TV. Android keeps that private until you allow Orchard to read it.",
            value = if (facts.titlesAllowed) "Allowed" else "Off",
            action = SettingsAction.AllowTitles.takeUnless { facts.titlesAllowed },
        )
        val sections = mutableListOf(
            SettingsSection(listOf(access)),
            SettingsSection(listOf(
                toggle(
                    facts, Flag.ContinueWatching, "Continue Watching", Art.Plate(Glyph.PlayCard, PlateColor.Orange),
                    "Show the films and episodes you have started above the app they belong to.",
                ),
                toggle(
                    facts, Flag.OtherTitles, "Other Titles", Art.Plate(Glyph.Rows, PlateColor.Indigo),
                    "Also show the rows an app publishes itself, such as recommendations and trending videos.",
                ),
            )),
        )
        if (publishers.isNotEmpty()) sections += SettingsSection(
            publishers.map { app ->
                val shown = app.packageName !in facts.settings.mutedShelves
                SettingsRow(
                    app.packageName, app.label, Art.App(app.id),
                    if (shown) "Titles from ${app.label} appear when you highlight it in the top row." else "${app.label} shows no titles in the top row.",
                    value = onOff(shown), action = SettingsAction.ToggleTitles(app.packageName),
                )
            },
            header = "Apps That Share Titles",
        )
        val waiting = facts.apps.filter { app ->
            val name = app.packageName.lowercase()
            ("tizentube" in name || "smarttube" in name) && app.packageName !in facts.publishers && app.packageName !in facts.settings.mutedShelves
        }
        if (facts.titlesAllowed && waiting.isNotEmpty()) sections += SettingsSection(waiting.map { withoutVideos(it, facts.smartTube) })
        if (!facts.titlesAllowed) sections += SettingsSection(
            listOf(SettingsRow(
                "adb", "Allow from a Computer", Art.Command(GRANT_TITLES),
                "Some TVs never show the question. $HOW_TO_ADB",
            )),
            header = "If Nothing Happens",
        )
        return SettingsPage("Continue Watching", sections)
    }

    /** A YouTube player that has nothing to show, and what would change that. */
    private fun withoutVideos(app: AppInfo, smartTube: SmartTubeState): SettingsRow {
        val (value, detail) = when (smartTube) {
            SmartTubeState.NeedsLauncher -> "Needs Projectivy Launcher" to
                "SmartTube only shares its videos on a TV that has a launcher it knows, and yours has none of them. " +
                "Select to install Projectivy Launcher from Google Play. You never have to open it."
            SmartTubeState.Silent -> "Waiting for SmartTube" to
                "Orchard has asked SmartTube for its videos. If none appear within a few minutes, open SmartTube and check that you are signed in, " +
                "and that Disable Channels Service is off in its settings, under Player and Developer Options."
            else -> "Needs SmartTube or YouTube" to
                "${app.label} doesn't share its suggestions with this TV. Keep SmartTube or the YouTube app installed and signed in to your account: " +
                "their videos then appear here and open in ${app.label}."
        }
        val action = SettingsAction.OpenStore("com.spocky.projengmenu").takeIf { smartTube == SmartTubeState.NeedsLauncher }
        return SettingsRow("needs:${app.packageName}", app.label, Art.App(app.id), detail, value = value, action = action)
    }

    private fun appearance(facts: SettingsFacts): SettingsPage {
        val wallpaper = facts.wallpapers.firstOrNull { it.id == facts.settings.wallpaper }
        return SettingsPage(
            title = "Appearance",
            sections = listOf(
                SettingsSection(listOfNotNull(
                    SettingsRow(
                        "wallpaper", "Wallpaper", Art.Picture(facts.settings.wallpaper),
                        "The picture behind your apps.",
                        value = wallpaper?.name, action = Open(PageId.Wallpaper),
                    ),
                    SettingsRow(
                        "blur", "Background Blur", Art.Picture(facts.settings.wallpaper, facts.settings.blur),
                        "How soft your wallpaper is behind the top row and its titles.",
                        value = blurName(facts.settings.blur), action = Open(PageId.BackgroundBlur),
                    ),
                    toggle(
                        facts, Flag.AppArtwork, "Artwork Behind Apps", Art.Plate(Glyph.Photo, PlateColor.Orange),
                        "Highlight an app and the artwork of what you are watching in it fills the screen.",
                    ).takeIf { facts.settings.prism },
                    toggle(
                        facts, Flag.MatchArtwork, "Artwork Behind Titles", Art.Plate(Glyph.Match, PlateColor.Teal),
                        "Move up to a title and its artwork fills the screen. When off, your wallpaper always stays.",
                    ),
                )),
                SettingsSection(listOfNotNull(
                    SettingsRow(
                        "accent", "Accent Color", Art.Plate(Glyph.Ring, PlateColor.Indigo), "The light around what you highlight.",
                        value = facts.settings.accent.title, action = Open(PageId.AccentColor),
                    ).takeIf { facts.settings.prism },
                    // Prism has its clock on the top bar.
                    toggle(
                        facts, Flag.Clock, "Clock", Art.Plate(Glyph.Clock, PlateColor.Blue),
                        "Show the time in the corner of the Home Screen.",
                    ).takeIf { !facts.settings.prism },
                    toggle(
                        facts, Flag.Clock24, "24-Hour Time", Art.Plate(Glyph.Clock24, PlateColor.Blue),
                        "Show 21:41 instead of 9:41.",
                    ),
                    SettingsRow(
                        "weather", "Weather", Art.Plate(Glyph.Weather, PlateColor.Blue),
                        "The sky and the temperature outside, in the corner across from the clock.",
                        value = if (facts.settings.showWeather) facts.weather?.place ?: "On" else "Off", action = Open(PageId.Weather),
                    ),
                )),
                SettingsSection(listOf(
                    toggle(
                        facts, Flag.IconParallax, "Icon Parallax", Art.Plate(Glyph.Tilt, PlateColor.Indigo),
                        "Let icons tilt towards where you came from, with light moving across them.",
                    ),
                    toggle(
                        facts, Flag.ReduceMotion, "Reduce Motion", Art.Plate(Glyph.Motion, PlateColor.Graphite),
                        "Replace zooms and tilts with simple fades.",
                    ),
                    toggle(
                        facts, Flag.NavigationSounds, "Navigation Sounds", Art.Plate(Glyph.Speaker, PlateColor.Pink),
                        "Play a soft click as you move around.",
                    ),
                )),
            ),
        )
    }

    private fun wallpaper(facts: SettingsFacts) = SettingsPage(
        title = "Wallpaper",
        sections = facts.wallpapers.groupBy { it.group }.toSortedMap().map { (group, pictures) ->
            SettingsSection(
                pictures.map {
                    SettingsRow(
                        it.id, it.name, Art.Picture(it.id), it.credit, checked = it.id == facts.settings.wallpaper, action = SettingsAction.Background(it.id),
                    )
                },
                header = group.title,
            )
        },
        start = facts.settings.wallpaper,
    )

    private fun blurName(amount: Int) = if (amount == 0) "Off" else "$amount"

    private fun backgroundBlur(facts: SettingsFacts) = SettingsPage(
        title = "Background Blur",
        sections = listOf(SettingsSection(BlurAmount.choices.map { amount ->
            SettingsRow(
                "$amount", blurName(amount), Art.Picture(facts.settings.wallpaper, amount),
                when (amount) {
                    0 -> "Your wallpaper stays sharp everywhere, also behind the rest of your apps."
                    in 1..15 -> "A little out of focus, so titles and logos stand out and you still see the picture."
                    in 16..35 -> "Soft shapes, with just enough left to recognize the picture."
                    else -> "Only the colors and the light of your wallpaper."
                },
                checked = facts.settings.blur == amount, action = SettingsAction.Blur(amount),
            )
        })),
        start = "${facts.settings.blur}",
    )

    private fun weather(facts: SettingsFacts): SettingsPage {
        val settings = facts.settings
        val plate = Art.Plate(Glyph.Weather, PlateColor.Blue)
        val chosen = settings.weatherPlace
        val here = facts.weather?.takeIf { chosen == null }?.place
        val search = facts.cities
        fun city(place: Place) = SettingsRow(
            "city:${place.name}/${place.region}/${place.latitude}", place.name, plate, place.region.ifEmpty { "Show the weather for ${place.name}." },
            checked = chosen == place, action = SettingsAction.WeatherIn(place),
        )
        val sections = mutableListOf(
            SettingsSection(listOf(
                toggle(
                    facts, Flag.Weather, "Weather", plate,
                    "Show the weather in the corner of the Home Screen. Weather data by Open-Meteo.com.",
                ),
                SettingsRow(
                    "degrees", "Temperature", plate, "Show temperatures in degrees Celsius or Fahrenheit.",
                    value = if (settings.usesFahrenheit) "Fahrenheit" else "Celsius", action = SettingsAction.Degrees(!settings.usesFahrenheit),
                ),
            )),
            SettingsSection(
                listOfNotNull(
                    SettingsRow(
                        "here", "Automatic", plate,
                        "Orchard asks an online service (GeoJS) roughly where your internet connection is. If it gets the town wrong, choose your city below.",
                        value = here, checked = chosen == null, action = SettingsAction.WeatherIn(null),
                    ),
                    chosen?.takeIf { search?.found?.contains(it) != true }?.let(::city),
                    SettingsRow(
                        "find", if (chosen == null) "Choose a City" else "Choose Another City", Art.Plate(Glyph.Search, PlateColor.Blue),
                        "Type the name of your city, or its first few letters.", action = SettingsAction.FindCity,
                    ),
                ),
                header = "Location",
            ),
        )
        if (search != null) sections += SettingsSection(
            search.found?.takeIf { it.isNotEmpty() }?.map(::city) ?: listOf(
                when {
                    search.failed -> SettingsRow("none", "No Answer", plate, "The city search can't be reached. Check your TV's internet connection, then try again.")
                    search.found == null -> SettingsRow("none", "Searching…", plate, "Looking for “${search.text}”.")
                    else -> SettingsRow("none", "No City Found", plate, "Nothing goes by the name of “${search.text}”. Try its first few letters, or a larger city nearby.")
                }
            ),
            header = "Results for “${search.text}”",
        )
        return SettingsPage("Weather", sections)
    }

    private fun defaultLauncher(facts: SettingsFacts): SettingsPage {
        val takeover = facts.homeServiceOn && facts.settings.homeButtonOverride
        val sections = mutableListOf(
            SettingsSection(listOf(
                SettingsRow(
                    "set", if (facts.isDefault) "Home Screen" else "Set as Default", Art.Plate(Glyph.HouseCheck, PlateColor.Green),
                    if (facts.isDefault) "Orchard is this TV's Home Screen. Press Select to choose another one in Android's settings."
                    else "Android asks which app should be your Home Screen. Choose Orchard, then Always if you are given the choice.",
                    value = if (facts.isDefault) "Orchard" else null, action = SettingsAction.SetAsDefault,
                ),
                SettingsRow(
                    "takeover", "Home Button Takeover", Art.Plate(Glyph.HomeButton, PlateColor.Indigo),
                    when {
                        !facts.homeServiceOn -> "For TVs that won't let go of their own Home Screen. Turn on Orchard Home Button in Android's Accessibility settings. " +
                            "It only sees which app is open and the Home button, never what's on your screen."
                        takeover -> "The Home button always brings you here. Press it twice for the App Switcher, or hold it for Control Center."
                        else -> "The Home button does whatever your TV decides."
                    },
                    value = onOff(takeover), action = SettingsAction.HomeTakeover,
                ),
            )),
        )
        if (!facts.isDefault || !facts.homeServiceOn) sections += SettingsSection(
            listOfNotNull(
                SettingsRow(
                    "adb-home", "Set Default from a Computer", Art.Command(SET_HOME), HOW_TO_ADB,
                ).takeUnless { facts.isDefault },
                SettingsRow(
                    "adb-restricted", "Allow Restricted Settings", Art.Command(ALLOW_RESTRICTED),
                    "If Android says that a setting is restricted for your security, run this command from a computer, then try again.",
                ).takeUnless { facts.homeServiceOn },
                SettingsRow(
                    "appinfo", "Orchard in App Info", Art.Plate(Glyph.Gear, PlateColor.Graphite),
                    "Permissions and defaults that Android keeps for Orchard.", action = SettingsAction.OwnAppInfo,
                ),
            ),
            header = "If Your TV Doesn't Allow It",
        )
        return SettingsPage("Default Launcher", sections)
    }

    private fun remote(facts: SettingsFacts): SettingsPage {
        fun tip(title: String, how: String, button: RemoteButton, gesture: Gesture, detail: String) =
            SettingsRow(title, title, Art.Remote(button, gesture), detail, value = how)
        return SettingsPage(
            title = "Remotes and Buttons",
            sections = listOf(
                SettingsSection(listOf(
                    tip("App Menu", "Hold Select", RemoteButton.Select, Gesture.Hold, "Hold Select on an app to move it, put it in a folder, hide it or delete it."),
                    tip("Titles", "Up", RemoteButton.Up, Gesture.Press, "In the top row, press Up to reach what the highlighted app has for you."),
                    tip("Back to Top", "Home", RemoteButton.Home, Gesture.Press, "From anywhere on the Home Screen, Home brings you back to the first app."),
                )),
                SettingsSection(listOf(
                    SettingsRow(
                        "switcher", "App Switcher Button", Art.Plate(Glyph.Remote, PlateColor.Indigo),
                        "Choose which button opens the apps you used last.",
                        value = switcherButtons(facts.settings), action = Open(PageId.SwitcherButton),
                    ),
                    tip("App Switcher", "Home Twice", RemoteButton.Home, Gesture.DoublePress, "Press Home twice to see the apps you used last, and press Up to close one."),
                    tip("Control Center", "Hold Back", RemoteButton.Back, Gesture.Hold, "Hold Back on the Home Screen for sleep, Wi-Fi, sound and more."),
                    tip("Control Center", "Menu", RemoteButton.Menu, Gesture.Press, "If your remote has a Menu button, one press opens Control Center.").copy(id = "center-menu"),
                )),
            ),
        )
    }

    private fun switcherButtons(settings: LauncherSettings): String {
        val chosen = settings.switcherButton.takeIf { it != SpareButtons.NONE }?.let(SpareButtons::nameOf)
        return chosen ?: if (settings.doubleBackSwitcher) "Back Twice" else "Home Twice"
    }

    private fun switcherButton(facts: SettingsFacts): SettingsPage {
        val button = facts.settings.switcherButton
        val chosen = button != SpareButtons.NONE
        val plate = Art.Plate(Glyph.Remote, PlateColor.Indigo)
        return SettingsPage(
            title = "App Switcher Button",
            sections = listOf(
                SettingsSection(listOf(
                    toggle(
                        facts, Flag.DoubleBack, "Press Back Twice", Art.Remote(RemoteButton.Back, Gesture.DoublePress),
                        "On the Home Screen, press Back twice quickly to see the apps you used last.",
                    ),
                )),
                SettingsSection(
                    listOfNotNull(
                        SettingsRow(
                            "learn", if (chosen) "Use Another Button" else "Choose a Button", plate,
                            when {
                                facts.listening -> "Press the button on your remote that should open the App Switcher. Press Back to cancel."
                                facts.homeServiceOn && facts.settings.homeButtonOverride -> "Use a button you don't need, such as a coloured one. It works in every app."
                                else -> "Use a button you don't need, such as a coloured one. It works on the Home Screen, and in every app once Home Button Takeover is on."
                            },
                            value = if (facts.listening) "Press a Button…" else if (chosen) SpareButtons.nameOf(button) else null,
                            action = SettingsAction.LearnButton,
                        ),
                        SettingsRow(
                            "forget", "Remove Button", plate, "${SpareButtons.nameOf(button)} goes back to what it did before.",
                            action = SettingsAction.ForgetButton,
                        ).takeIf { chosen },
                    ),
                    header = "Your Own Button",
                ),
            ),
        )
    }

    val screensaverChoices = listOf(0, 2, 5, 10, 15, 30)

    private fun minutes(count: Int, short: Boolean = false) = if (count == 0) "Never" else if (short) "$count min" else "$count Minutes"

    private fun screenSaver(facts: SettingsFacts): SettingsPage {
        val moon = Art.Plate(Glyph.Moon, PlateColor.Night)
        return SettingsPage(
            title = "Screen Saver",
            sections = listOf(
                SettingsSection(
                    screensaverChoices.map {
                        SettingsRow(
                            "$it", minutes(it), moon,
                            if (it == 0) "The Home Screen stays on until your TV turns itself off." else "Scenes appear when the Home Screen has been idle for $it minutes.",
                            checked = facts.settings.screensaverMinutes == it, action = SettingsAction.ScreensaverAfter(it),
                        )
                    },
                    header = "Start After",
                ),
                SettingsSection(listOf(
                    SettingsRow(
                        "preview", "Preview", Art.Plate(Glyph.Play, PlateColor.Night), "See it now. Any button brings you back.",
                        action = SettingsAction.PreviewScreensaver,
                    ),
                )),
            ),
            start = "${facts.settings.screensaverMinutes}",
        )
    }

    private fun name(tier: GlassTier) = tier.name

    private fun performance(facts: SettingsFacts) = SettingsPage(
        title = "Performance",
        sections = listOf(
            SettingsSection(listOf(optimize(facts.optimizer))),
            SettingsSection(listOf(
                SettingsRow(
                    "glass", "Glass Quality", Art.Glass(facts.settings.glass),
                    "How panels bend and blur what is behind them.",
                    value = facts.settings.glass.name, action = Open(PageId.GlassQuality),
                ),
                SettingsRow(
                    "tier", "Glass in Use", Art.Glass(facts.settings.glass),
                    if (facts.settings.glass == GlassQuality.Auto) "Orchard measures how smoothly this TV animates and picks the richest glass that keeps up."
                    else "You chose this one yourself. Set Glass Quality to Auto to let Orchard decide.",
                    value = name(facts.glassInUse),
                ),
            )),
            SettingsSection(listOf(
                SettingsRow(
                    "memory", "Memory", Art.Memory(facts.usedMb, facts.totalMb),
                    "What Android and your apps are using right now. Android closes apps on its own when it needs room.",
                    value = "${gigabytes(facts.usedMb)} of ${gigabytes(facts.totalMb)}",
                ),
                SettingsRow(
                    "free", "Free Up Memory", Art.Memory(facts.usedMb, facts.totalMb),
                    "Stop apps that are only waiting in the background. Anything that is playing keeps playing.",
                    value = facts.freedMb?.let { if (it > 0) "$it MB Freed" else "Nothing to Free" }, action = SettingsAction.FreeMemory,
                ),
            )),
        ),
    )

    private fun optimize(state: OptimizerState): SettingsRow {
        val (value, detail) = when (state) {
            OptimizerState.Unknown -> null to "Checking how Orchard is installed on this TV."
            OptimizerState.Needed -> "Recommended" to
                "Android only translates Orchard as it goes, which makes it stutter. This installs Orchard over itself once more, translated for this " +
                "TV's processor. If Android asks, allow Orchard to install apps, then choose Update. The screen goes dark for a minute or two."
            OptimizerState.Working -> "Preparing…" to "Choose Update if Android asks. The screen then goes dark for a minute or two until Orchard is back, with all your settings. Leave the TV on."
            OptimizerState.Failed -> "Try Again" to
                "Android did not install Orchard. Try once more, and allow Orchard to install apps if you are asked. It only ever installs itself."
            OptimizerState.Refused -> "Not Yet" to
                "Orchard was installed again, but your TV left it as it was. Android will catch up on its own while the TV is idle. You can also try once more."
            OptimizerState.Optimized -> "Done" to "Orchard is translated for this TV's processor and runs as fast as it can."
            OptimizerState.Unsupported -> "Automatic" to "This version of Android translates Orchard on its own, while the TV is idle."
        }
        val possible = state == OptimizerState.Needed || state == OptimizerState.Failed || state == OptimizerState.Refused
        return SettingsRow("optimize", "Optimize for This TV", Art.Plate(Glyph.Bolt, PlateColor.Orange), detail, value, SettingsAction.Optimize.takeIf { possible })
    }

    fun gigabytes(mb: Int): String = String.format(Locale.US, "%.1f GB", mb / 1024f)

    private fun glassQuality(facts: SettingsFacts): SettingsPage {
        fun option(quality: GlassQuality, detail: String) = SettingsRow(
            quality.name, quality.name, Art.Glass(quality), detail, checked = facts.settings.glass == quality, action = SettingsAction.Glass(quality),
        )
        return SettingsPage(
            title = "Glass Quality",
            sections = listOf(SettingsSection(listOf(
                option(
                    GlassQuality.Auto,
                    if (facts.settings.prism) "Light bends at the edges of every panel. Prism does that in a way any TV can keep up with, so there is nothing to step down from."
                    else "Orchard starts with the best glass this TV supports and picks a lighter one if animations are not smooth. The blur always stays.",
                ),
                option(GlassQuality.Liquid, if (facts.settings.prism) "The same as Auto in Prism. In Classic it needs Android 13." else "Light bends at the edges of every panel, as if it were real glass. Needs Android 13 and a capable graphics chip."),
                option(GlassQuality.Frosted, "Softly blurred glass without the bending. Looks great on any TV and is easy to draw."),
                option(GlassQuality.Reduced, "Plain translucent panels with no blur, for the smallest boxes."),
            ))),
            start = facts.settings.glass.name,
        )
    }

    private fun about(facts: SettingsFacts): SettingsPage {
        val tv = Art.Plate(Glyph.Tv, PlateColor.Graphite)
        val license = Art.Plate(Glyph.Document, PlateColor.Graphite)
        val thisTv = "Details about this TV."
        return SettingsPage(
            title = "About",
            sections = listOf(
                SettingsSection(listOf(
                    SettingsRow(
                        "version", "Orchard", Art.Plate(Glyph.House, PlateColor.Green),
                        "A Home Screen for Android TV. Orchard is not made by or connected with Apple or Google.", value = facts.device.version,
                    ),
                    SettingsRow("name", "Name", tv, thisTv, value = facts.device.name),
                    SettingsRow("model", "Model", tv, thisTv, value = facts.device.model),
                    SettingsRow("android", "Android", tv, thisTv, value = facts.device.android),
                    SettingsRow("abi", "Processor", tv, thisTv, value = facts.device.abi),
                )),
                SettingsSection(
                    listOf(
                        SettingsRow(
                            "inter", "Inter", license, "The typeface used throughout Orchard. Copyright The Inter Project Authors. SIL Open Font License 1.1.",
                            value = "OFL 1.1",
                        ),
                        SettingsRow(
                            "backdrop", "Backdrop", license, "The liquid glass effect, by Kyant0. Apache License 2.0.", value = "Apache 2.0",
                        ),
                        SettingsRow(
                            "weather", "Weather Data", license, "Weather data by Open-Meteo.com, city names from GeoNames. Creative Commons Attribution 4.0.", value = "CC BY 4.0",
                        ),
                        SettingsRow(
                            "photos", "Wallpaper Photos", license,
                            "Photographers on Unsplash and Pexels, and NASA. Northern Lights and Sea Arch by Brendon Porter and Ryan Gorley, cropped, CC BY-SA 4.0.",
                        ),
                        SettingsRow(
                            "libraries", "AndroidX, Kotlin and Coil", license,
                            "Jetpack Compose and AndroidX by Google, Kotlin by JetBrains, and Coil by its contributors. Apache License 2.0.", value = "Apache 2.0",
                        ),
                    ),
                    header = "Licenses",
                ),
            ),
        )
    }
}
