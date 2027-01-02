package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** Which of the launcher's two home screens is in use. */
enum class Look {
    /** Top bar, magnifying dock, one feed of titles from every app, and a sheet with all apps. */
    Prism,

    /** The first one, in the manner of Apple TV. */
    Classic,
}

/** What the light around a focused element is tinted with. */
enum class Accent(val title: String, val argb: Long?) {
    /** Taken from the picture that fills the screen. */
    Artwork("Match Artwork", null),
    White("White", 0xFFF2F4FF),
    Blue("Blue", 0xFF4DA3FF),
    Violet("Violet", 0xFFA78BFF),
    Pink("Pink", 0xFFFF7AB8),
    Red("Red", 0xFFFF6257),
    Orange("Orange", 0xFFFFA544),
    Green("Green", 0xFF57DE86),
    Teal("Teal", 0xFF55DCEB),
}

/** Everything the top bar can hold. */
enum class BarItem(val title: String, val about: String) {
    Home("Home", "The first page: your apps, and what you are watching."),
    AllApps("Apps", "The page with every app and folder."),
    Search("Search", "Finds apps, titles and YouTube videos."),
    Assistant("Assistant", "Starts the voice assistant."),
    Recents("Recent Apps", "Shows the apps you used last, to go back to one or close it."),
    NowPlaying("Now Playing", "What is playing right now. Select pauses it and goes on."),
    Weather("Weather", "The sky and the temperature outside."),
    Date("Date", "The day of the week and the date."),
    Clock("Clock", "The time. Select opens the Control Panel."),
    Network("Network", "Whether and how your TV is connected."),
    Bluetooth("Bluetooth", "What is connected, such as headphones. Select opens Bluetooth settings."),
    Sound("Sound", "Whether the sound is on. Select opens your TV's sound settings."),
    Display("Display", "Opens your TV's picture and display settings."),
    Memory("Memory", "How much memory is in use. Select frees some."),
    SleepTimer("Sleep Timer", "Puts the TV to sleep after a while. Each press adds time."),
    Wallpaper("Next Wallpaper", "Changes to the next wallpaper."),
    Screensaver("Screen Saver", "Starts the screen saver now."),
    Control("Control Panel", "Opens the Control Panel: volume, network, what is playing and more."),
    Settings("Settings", "Opens the launcher's settings."),
    Sleep("Sleep", "Puts the TV to sleep."),
}

enum class BarSide { Left, Center, Right }

@Immutable
@Serializable
data class BarEntry(val item: BarItem = BarItem.Clock, val side: BarSide = BarSide.Left)

/** What the top bar stands on. */
enum class BarStyle(val title: String) {
    /** Each side on a pane of its own. */
    Islands("Islands"),

    /** One pane across the whole screen. */
    Bar("Full Width"),

    /** Nothing at all. */
    Clear("No Background"),
}

object TopBar {
    val Default = listOf(
        BarEntry(BarItem.Home, BarSide.Left), BarEntry(BarItem.AllApps, BarSide.Left), BarEntry(BarItem.Search, BarSide.Left),
        BarEntry(BarItem.Recents, BarSide.Left),
        BarEntry(BarItem.NowPlaying, BarSide.Center),
        BarEntry(BarItem.Weather, BarSide.Right), BarEntry(BarItem.Network, BarSide.Right), BarEntry(BarItem.Control, BarSide.Right),
        BarEntry(BarItem.Settings, BarSide.Right), BarEntry(BarItem.Clock, BarSide.Right),
    )
}

/** In the order they stand on screen, each at most once. */
fun List<BarEntry>.tidy(): List<BarEntry> = distinctBy { it.item }.sortedBy { it.side.ordinal }

fun List<BarEntry>.sideOf(item: BarItem): BarSide? = firstOrNull { it.item == item }?.side

/** Puts [item] at the end of [side], or takes it off the bar when null. */
fun List<BarEntry>.place(item: BarItem, side: BarSide?): List<BarEntry> {
    val without = filter { it.item != item }
    return (if (side == null) without else without + BarEntry(item, side)).tidy()
}

/** One step for an item that is being carried: past its neighbour, or over to the next side when it has none there. */
fun List<BarEntry>.carry(item: BarItem, step: Int): List<BarEntry> {
    val from = indexOfFirst { it.item == item }
    if (from < 0) return this
    val side = this[from].side
    val neighbour = getOrNull(from + step)
    if (neighbour != null && neighbour.side == side) return toMutableList().apply { add(from + step, removeAt(from)) }
    val next = BarSide.entries.getOrNull(side.ordinal + step) ?: return this
    val without = filter { it.item != item }
    val at = if (step > 0) without.indexOfFirst { it.side.ordinal >= next.ordinal }.let { if (it < 0) without.size else it }
    else without.indexOfLast { it.side.ordinal <= next.ordinal } + 1
    return without.toMutableList().apply { add(at, BarEntry(item, next)) }
}
