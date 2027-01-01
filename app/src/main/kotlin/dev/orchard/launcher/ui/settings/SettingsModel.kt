package dev.orchard.launcher.ui.settings

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.input.SpareButtons
import dev.orchard.launcher.model.Accent
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.BarSide
import dev.orchard.launcher.model.BarStyle
import dev.orchard.launcher.model.GlassQuality
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.Look
import dev.orchard.launcher.model.OptimizerState
import dev.orchard.launcher.model.Place
import dev.orchard.launcher.model.SmartTubeState
import dev.orchard.launcher.model.TopBar
import dev.orchard.launcher.model.Wallpaper
import dev.orchard.launcher.model.Weather
import dev.orchard.launcher.model.hide
import dev.orchard.launcher.model.isInDock
import dev.orchard.launcher.model.place
import dev.orchard.launcher.model.placeInDock
import dev.orchard.launcher.model.placeInGrid
import dev.orchard.launcher.model.unhide

enum class PageId {
    Root,
    Interface, TopBar, AccentColor,
    HomeScreen, TopRow, IconSize, HiddenApps, ResetLayout,
    ContinueWatching,
    Appearance, Wallpaper, BackgroundBlur, Weather,
    DefaultLauncher,
    Remote, SwitcherButton,
    ScreenSaver,
    Performance, GlassQuality,
    About,
}

/** One screen of Settings, as plain data: [SettingsPages] builds it and the UI only draws it. */
@Immutable
data class SettingsPage(
    val title: String,
    val sections: List<SettingsSection>,
    /** Id of the row to start on; the first one if null. */
    val start: String? = null,
) {
    val rows: List<SettingsRow> = sections.flatMap { it.rows }
}

@Immutable
data class SettingsSection(val rows: List<SettingsRow>, val header: String? = null)

@Immutable
data class SettingsRow(
    val id: String,
    val title: String,
    /** The picture and the paragraph shown on the left while this row is focused. */
    val art: Art,
    val detail: String,
    val value: String? = null,
    /** Null = a row that is only there to be read. */
    val action: SettingsAction? = null,
    /** Shows a checkmark when true; null = not a choice. */
    val checked: Boolean? = null,
    val destructive: Boolean = false,
) {
    val opensPage: Boolean get() = action is SettingsAction.Open
}

/** The large picture on the left. */
@Immutable
sealed interface Art {
    data class Plate(val glyph: Glyph, val color: PlateColor) : Art
    data class App(val id: String) : Art
    data class Picture(val wallpaper: String, val blur: Int = 0) : Art

    /** Home in miniature, at this many columns. */
    data class Home(val columns: Int) : Art
    data class Glass(val quality: GlassQuality) : Art

    /** One of the two home screens in miniature. */
    data class Screen(val look: Look) : Art
    data class Remote(val button: RemoteButton, val gesture: Gesture) : Art
    data class Command(val line: String) : Art
    data class Memory(val usedMb: Int, val totalMb: Int) : Art
}

enum class PlateColor(val top: Color, val bottom: Color) {
    Blue(Color(0xFF4DA3FF), Color(0xFF0A62E0)),
    Indigo(Color(0xFF8583F7), Color(0xFF4744C9)),
    Orange(Color(0xFFFFB340), Color(0xFFF07A0A)),
    Teal(Color(0xFF63DCEB), Color(0xFF1E97B0)),
    Green(Color(0xFF5BE07C), Color(0xFF1FA644)),
    Red(Color(0xFFFF7A70), Color(0xFFE0322A)),
    Pink(Color(0xFFFF7AA8), Color(0xFFDB2F68)),
    Night(Color(0xFF4A4C8C), Color(0xFF1B1C45)),
    Graphite(Color(0xFF9A9AA2), Color(0xFF5C5C64)),
}

enum class RemoteButton { Select, Up, Back, Home, Menu, PlayPause }
enum class Gesture { Press, DoublePress, Hold }

/** What selecting a row does. */
@Immutable
sealed interface SettingsAction {
    data class Open(val page: PageId) : SettingsAction
    data class Toggle(val flag: Flag) : SettingsAction
    data class Columns(val count: Int) : SettingsAction
    data class Wear(val look: Look) : SettingsAction
    data class Light(val accent: Accent) : SettingsAction
    /** Null = off the bar. */
    data class OnBar(val item: BarItem, val side: BarSide?) : SettingsAction
    data class BarBackground(val style: BarStyle) : SettingsAction
    data object ResetBar : SettingsAction
    data class Glass(val quality: GlassQuality) : SettingsAction
    data class Background(val wallpaper: String) : SettingsAction
    data class Blur(val amount: Int) : SettingsAction
    data class Degrees(val fahrenheit: Boolean) : SettingsAction
    /** Null = wherever the TV is. */
    data class WeatherIn(val place: Place?) : SettingsAction
    data object FindCity : SettingsAction
    data object Optimize : SettingsAction
    data class ScreensaverAfter(val minutes: Int) : SettingsAction
    data class ToggleTitles(val packageName: String) : SettingsAction
    data class ToggleDock(val appId: String) : SettingsAction
    data class ToggleHidden(val appId: String) : SettingsAction
    data object ArrangeApps : SettingsAction
    data object ResetLayout : SettingsAction
    data object GoBack : SettingsAction
    data object LearnButton : SettingsAction
    data object ForgetButton : SettingsAction
    data object AllowTitles : SettingsAction
    data class OpenStore(val packageName: String) : SettingsAction
    data object SetAsDefault : SettingsAction
    data object HomeTakeover : SettingsAction
    data object OwnAppInfo : SettingsAction
    data object PreviewScreensaver : SettingsAction
    data object FreeMemory : SettingsAction
    data object AndroidSettings : SettingsAction
}

/** The on/off settings. */
enum class Flag(val get: (LauncherSettings) -> Boolean, val set: LauncherSettings.(Boolean) -> LauncherSettings) {
    ContinueWatching({ it.showContinueWatching }, { copy(showContinueWatching = it) }),
    OtherTitles({ it.showChannels }, { copy(showChannels = it) }),
    MatchArtwork({ it.dynamicBackground }, { copy(dynamicBackground = it) }),
    IconParallax({ it.iconTilt }, { copy(iconTilt = it) }),
    Clock({ it.showClock }, { copy(showClock = it) }),
    Weather({ it.showWeather }, { copy(showWeather = it) }),
    Clock24({ it.clock24h }, { copy(clock24h = it) }),
    ReduceMotion({ it.reduceMotion }, { copy(reduceMotion = it) }),
    NavigationSounds({ it.navigationSounds }, { copy(navigationSounds = it) }),
    HomeButton({ it.homeButtonOverride }, { copy(homeButtonOverride = it) }),
    AppArtwork({ it.appArtwork }, { copy(appArtwork = it) }),
    DockRecents({ it.dockRecents }, { copy(dockRecents = it) }),
    DoubleBack({ it.doubleBackSwitcher }, { copy(doubleBackSwitcher = it) }),
}

/** The settings after [action], or the same instance if it is not about them. */
fun LauncherSettings.after(action: SettingsAction): LauncherSettings = when (action) {
    is SettingsAction.Toggle -> action.flag.set(this, !action.flag.get(this))
    is SettingsAction.Columns -> copy(columns = action.count)
    is SettingsAction.Wear -> copy(look = action.look)
    is SettingsAction.Light -> copy(accent = action.accent)
    is SettingsAction.OnBar -> copy(topBar = topBar.place(action.item, action.side))
    is SettingsAction.BarBackground -> copy(barStyle = action.style)
    SettingsAction.ResetBar -> copy(topBar = TopBar.Default, barStyle = BarStyle.Clear)
    is SettingsAction.Glass -> copy(glass = action.quality)
    is SettingsAction.Background -> copy(wallpaper = action.wallpaper)
    is SettingsAction.Blur -> copy(blur = action.amount)
    is SettingsAction.Degrees -> copy(fahrenheit = action.fahrenheit)
    is SettingsAction.WeatherIn -> copy(weatherPlace = action.place)
    is SettingsAction.ScreensaverAfter -> copy(screensaverMinutes = action.minutes)
    SettingsAction.ForgetButton -> copy(switcherButton = SpareButtons.NONE)
    is SettingsAction.ToggleTitles ->
        copy(mutedShelves = if (action.packageName in mutedShelves) mutedShelves - action.packageName else mutedShelves + action.packageName)
    else -> this
}

/** The layout after [action], or the same instance if it is not about it or there is no room in the Dock. */
fun HomeLayout.after(action: SettingsAction, dockCapacity: Int): HomeLayout = when (action) {
    is SettingsAction.ToggleDock -> when {
        isInDock(action.appId) -> placeInGrid(action.appId, 0)
        dock.size < dockCapacity -> placeInDock(action.appId, dock.size, dockCapacity)
        else -> this
    }
    is SettingsAction.ToggleHidden -> if (action.appId in hidden) unhide(action.appId) else hide(action.appId)
    else -> this
}

/** Moves a Dock app by [step] places; the same instance at either end. */
fun HomeLayout.moveInDock(id: String, step: Int): HomeLayout {
    val from = dock.indexOf(id)
    val to = from + step
    if (from < 0 || to !in dock.indices) return this
    return copy(dock = dock.toMutableList().apply { add(to, removeAt(from)) })
}

/** Everything the pages depend on. */
@Immutable
data class SettingsFacts(
    val settings: LauncherSettings,
    val layout: HomeLayout,
    /** Sorted by name. */
    val apps: List<AppInfo>,
    /** Packages that publish titles. */
    val publishers: Set<String>,
    val titlesAllowed: Boolean,
    val isDefault: Boolean,
    val homeServiceOn: Boolean,
    val glassInUse: GlassTier,
    val wallpapers: List<Wallpaper>,
    val usedMb: Int,
    val totalMb: Int,
    /** What the last "Free Up Memory" brought, or null before the first. */
    val freedMb: Int?,
    val device: DeviceFacts,
    /** Waiting for the user to press the button that should open the App Switcher. */
    val listening: Boolean = false,
    val smartTube: SmartTubeState = SmartTubeState.Missing,
    val weather: Weather? = null,
    val cities: CitySearch? = null,
    val optimizer: OptimizerState = OptimizerState.Optimized,
)

/** What was typed, and the places it could be: null while asking, and if that [failed]. */
@Immutable
data class CitySearch(val text: String, val found: List<Place>? = null, val failed: Boolean = false)

@Immutable
data class DeviceFacts(val name: String, val model: String, val android: String, val abi: String, val version: String)
