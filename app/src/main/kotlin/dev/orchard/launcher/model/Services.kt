package dev.orchard.launcher.model

import android.app.Activity
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

/** Installed apps. Null until the first load finishes. Hot: follows installs, updates and removals. */
interface AppSource {
    val apps: StateFlow<List<AppInfo>?>
}

/** Continue Watching and channels per package, from Android TV's shared TV database. */
interface ShelfSource {
    val shelves: StateFlow<Map<String, ShelfContent>>

    /** Whether Android lets us read other apps' titles (READ_TV_LISTINGS). */
    val hasAccess: StateFlow<Boolean>

    /** Where YouTube suggestions stand: most YouTube players only have those that SmartTube shares. */
    val smartTube: StateFlow<SmartTubeState>

    /** Re-reads the database; cheap to call on every resume. */
    fun refresh()

    /** Hides one title from Continue Watching ("Remove from Continue Watching"). */
    fun dismiss(item: ShelfItem)
}

enum class SmartTubeState {
    Missing,

    /** It refuses to share anything, because it finds none of the launchers it knows. */
    NeedsLauncher,

    /** It was asked, but has not shared anything yet. */
    Silent,
    Sharing,
}

interface LayoutStore {
    /** Null until read from disk and reconciled with the installed apps. */
    val layout: StateFlow<HomeLayout?>
    fun update(transform: (HomeLayout) -> HomeLayout)

    /** Back to the first-run arrangement. */
    fun reset()
}

interface SettingsStore {
    val settings: StateFlow<LauncherSettings>
    fun update(transform: (LauncherSettings) -> LauncherSettings)
}

/** Decodes artwork off the main thread, sized for its use, with a small memory cache. */
interface ArtworkLoader {
    /** A thumbnail cropped to fill [width] x [height] px, or null if it cannot be loaded. */
    suspend fun thumbnail(uri: String, width: Int, height: Int): ImageBitmap?

    /** The same thumbnail if it is already in memory; lets a tile draw it on its first frame. */
    fun cachedThumbnail(uri: String, width: Int, height: Int): ImageBitmap?

    /**
     * Artwork finished as a title's card: with round corners of [corner] px, light on its edge and, if [shaded], a shade
     * to read its progress on.
     */
    suspend fun card(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean): ImageBitmap?

    /** The same card if it is already in memory. */
    fun cachedCard(uri: String, width: Int, height: Int, corner: Int, shaded: Boolean): ImageBitmap?

    /** Full-screen artwork with its blurred copy. */
    suspend fun scene(uri: String): SceneArt?

    /** A scene painted from an app's icon colours: its card in the App Switcher when it publishes nothing. */
    suspend fun appScene(app: AppInfo): SceneArt

    /** A built-in wallpaper. */
    suspend fun wallpaper(id: String): SceneArt

    val wallpapers: List<Wallpaper>

    /** The same wallpaper as it is behind the Dock: out of focus by [blur] (see [BlurAmount]), and never too bright for a white logo. */
    suspend fun softWallpaper(id: String, blur: Int): SceneArt

    /** An app's logo by itself, to stand on a wallpaper. Null if its icon only works as a whole. */
    suspend fun logo(app: AppInfo): ImageBitmap?

    /** Whether [logo] would return at once, and what. */
    fun cachedLogo(app: AppInfo): KnownLogo?
}

/** [image] is null for an app whose icon only works as a whole. */
class KnownLogo(val image: ImageBitmap?)

class Wallpaper(val id: String, val name: String, val group: Group = Group.Original, val credit: String = "") {
    enum class Group(val title: String) { Silk("Silk"), Nature("Nature"), Space("Space"), Original("Orchard Originals") }
}

/** Apps opened from (or seen by) the launcher, most recent first. */
interface RecentsSource {
    val recents: StateFlow<List<RecentApp>>
    fun record(appId: String)
    fun recordPackage(packageName: String)

    /** Removes it from the switcher and asks Android to stop its background processes. */
    fun close(appId: String)
    fun closeAll()
}

interface NowPlayingSource {
    val nowPlaying: StateFlow<NowPlaying?>
    val hasAccess: Boolean
    fun playPause()
    fun next()
    fun previous()
}

/** Everything that leaves the launcher or touches the system. */
interface SystemActions {
    /** Starts an app. [Activity] transitions are suppressed: the launcher has already drawn the zoom. */
    fun launchApp(app: AppInfo): Boolean

    /** Plays or opens a Top Shelf title. Falls back to opening the app. */
    fun openShelfItem(item: ShelfItem, app: AppInfo?): Boolean
    fun appDetails(packageName: String)
    fun uninstall(packageName: String)

    /** Shows an app in the TV's app store. */
    fun openStore(packageName: String): Boolean

    /** Shows what the app store has for [words]. */
    fun searchStore(words: String): Boolean

    fun isDefaultLauncher(): Boolean

    /** Opens the system's "choose a Home app" prompt, or the closest screen this device has. */
    fun requestDefaultLauncher(): Boolean
    fun isHomeServiceEnabled(): Boolean
    fun openAccessibilitySettings(): Boolean

    /** Asks for the "read TV listings" permission; result arrives through [ShelfSource.hasAccess]. */
    fun requestTvListingsPermission()
    fun openNotificationAccessSettings(): Boolean

    fun openSystemSettings(): Boolean
    fun openWifiSettings(): Boolean
    fun openBluetoothSettings(): Boolean
    fun openSoundSettings(): Boolean
    fun openDisplaySettings(): Boolean
    fun startAssistant(): Boolean

    /** Puts the TV to sleep; false when the accessibility service that allows it is off. */
    fun sleep(): Boolean
    fun openPowerMenu(): Boolean

    val sound: StateFlow<SoundState>
    val bluetooth: StateFlow<BluetoothState>

    /** The launcher is in front again: looks at whatever may have changed meanwhile. */
    fun refresh()

    /** One step louder (+1) or quieter (-1); returns where that leads. */
    fun changeVolume(step: Int): Float?

    /** Used / total memory in MB. */
    fun memory(): Pair<Int, Int>

    /** Stops cached background apps; returns freed MB. */
    fun freeMemory(): Int

    fun networkState(): NetworkState
    fun deviceName(): String
    fun playSound(sound: UiSound)
}

enum class OptimizerState {
    /** Still being found out. */
    Unknown,

    /** This Android compiles apps when it likes and nothing can be done about it. */
    Unsupported,
    Needed, Working,

    /** The installation did not go through. */
    Failed,

    /** It did, and Android left the code as it was. */
    Refused,
    Optimized,
}

/** Has the launcher compiled for this very TV, which makes everything it does several times faster to work out. */
interface Optimizer {
    val state: StateFlow<OptimizerState>

    /** This version has been offered to the user before. */
    val offered: Boolean
    fun markOffered()

    /** Closes the launcher for a moment if all goes well, after Android has asked the user. */
    fun start()

    /** The launcher is in front again; goes on if the user was away to allow this. */
    fun resumed()
}

/** [level] is how loud media is, 0..1, or null when the TV leaves that to something else, such as a receiver. */
@Immutable
data class SoundState(val level: Float? = null, val muted: Boolean = false)

/** [devices] are the names of what is connected, headphones and speakers first. The TV's remote is not among them. */
@Immutable
data class BluetoothState(val on: Boolean = true, val devices: List<String> = emptyList()) {
    val connected: Boolean get() = devices.isNotEmpty()

    /** "WH-1000XM4", or null. */
    val names: String? get() = devices.joinToString(", ").ifEmpty { null }
}

enum class NetworkState { Offline, Wifi, Ethernet }

enum class UiSound { Move, Select, Edge }

/** The launcher's dependencies, so the UI can run unchanged on fakes in tests and captures. */
class LauncherServices(
    val apps: AppSource,
    val shelf: ShelfSource,
    val layout: LayoutStore,
    val settings: SettingsStore,
    val artwork: ArtworkLoader,
    val recents: RecentsSource,
    val nowPlaying: NowPlayingSource,
    val system: SystemActions,
    val weather: WeatherSource,
    val optimizer: Optimizer,
    val videos: VideoSearch,
)
