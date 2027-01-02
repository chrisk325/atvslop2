package dev.orchard.launcher

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import dev.orchard.launcher.design.FrozenScreen
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.IconGrid
import dev.orchard.launcher.design.IconShape
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Typesetter
import dev.orchard.launcher.input.FocusHint
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LauncherServices
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.OptimizerState
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.ui.home.HomeState
import dev.orchard.launcher.ui.onboarding.OnboardingState
import dev.orchard.launcher.ui.onboarding.OnboardingStep
import dev.orchard.launcher.ui.overlay.ContextMenuState
import dev.orchard.launcher.ui.overlay.ControlCenterState
import dev.orchard.launcher.ui.overlay.FolderState
import dev.orchard.launcher.ui.overlay.ScreensaverState
import dev.orchard.launcher.ui.overlay.SleepTimer
import dev.orchard.launcher.ui.overlay.SwitcherState
import dev.orchard.launcher.ui.prism.PrismPanelState
import dev.orchard.launcher.ui.prism.PrismState
import dev.orchard.launcher.ui.search.SearchState
import dev.orchard.launcher.ui.settings.PageId
import dev.orchard.launcher.ui.settings.SettingsState
import dev.orchard.launcher.ui.shelf.ShelfState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Ids of tiles that open part of the launcher instead of another app. */
object BuiltIn {
    const val Settings = "orchard:settings"
}

/** What a long press was on. */
sealed interface MenuTarget {
    data class App(val id: String, val folderId: String? = null) : MenuTarget
    data class Folder(val folderId: String) : MenuTarget
    data class Title(val item: ShelfItem) : MenuTarget
    data class Bar(val item: BarItem) : MenuTarget
}

enum class OverlayBackdrop {
    /** The blurred screen fades in over everything below. */
    Blur,

    /** The screen below stays visible, slightly dimmed; only the overlay's glass samples the blur. */
    Dim,

    /** The overlay covers the screen itself. */
    Opaque,
}

/** Something on top of Home. Anchors are the opening tile's rectangle in canvas px. */
sealed interface Overlay {
    val backdrop: OverlayBackdrop

    data class ContextMenu(val target: MenuTarget, val anchor: Rect) : Overlay {
        override val backdrop get() = OverlayBackdrop.Blur
    }
    data class Folder(val folderId: String, val anchor: Rect) : Overlay {
        override val backdrop get() = OverlayBackdrop.Blur
    }
    data object Switcher : Overlay {
        override val backdrop get() = OverlayBackdrop.Blur
    }
    /** Finds apps, titles and YouTube videos. */
    data object Search : Overlay {
        override val backdrop get() = OverlayBackdrop.Blur
    }
    data object ControlCenter : Overlay {
        override val backdrop get() = OverlayBackdrop.Dim
    }
    /** Opens on [page], from where Back leads to the first one. */
    data class Settings(val anchor: Rect?, val page: PageId? = null) : Overlay {
        override val backdrop get() = OverlayBackdrop.Opaque
    }
    data object Onboarding : Overlay {
        override val backdrop get() = OverlayBackdrop.Opaque
    }

    /** The offer to compile the launcher, once after each update. */
    data object Optimize : Overlay {
        override val backdrop get() = OverlayBackdrop.Opaque
    }
    data object Screensaver : Overlay {
        override val backdrop get() = OverlayBackdrop.Opaque
    }
}

@Stable
class OverlayEntry(val overlay: Overlay, val serial: Int, below: GlassSource, val prism: Boolean = false) {
    /** Prism's menus, folders and settings are panels over a home screen that stays in view, only darker. */
    val backdrop: OverlayBackdrop = when (overlay) {
        is Overlay.Settings, is Overlay.ContextMenu, is Overlay.Folder, Overlay.Switcher -> if (prism) OverlayBackdrop.Dim else overlay.backdrop
        else -> overlay.backdrop
    }

    /** 0 = not there, 1 = fully open. The root drives it; draw everything as a function of it. */
    val presence = Moving(0f)

    /** The blurred screen below; already provided as LocalGlassSource inside the overlay. */
    val frozen = FrozenScreen(below)

    /** Leaving: keep drawing until [presence] reaches 0, but take no more keys. */
    var closing by mutableStateOf(false)

    lateinit var state: KeyTarget
}

/** An icon or artwork growing into the app it opens. */
@androidx.compose.runtime.Immutable
class LaunchSource(
    val key: String,
    val image: ImageBitmap?,
    val rect: Rect,
    val corner: Float,
    val accent: Color,
    val accentDeep: Color,
    /** How far the tile was pressed in when it was let go, 0..1; the zoom springs back from there. */
    val pressed: Float = 0f,
    /** [image] has its round corners painted in. */
    val rounded: Boolean = false,

    /** Shown once [image] has filled the screen. */
    val icon: ImageBitmap? = null,
)

/** The launcher's single source of truth. UI state holders hang off it and talk to each other through it. */
@Stable
class LauncherState(
    val services: LauncherServices,
    val scope: CoroutineScope,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) : KeyTarget {
    var apps by mutableStateOf<Map<String, AppInfo>>(emptyMap())
        private set
    var layout by mutableStateOf(HomeLayout())
        private set
    var shelves by mutableStateOf<Map<String, ShelfContent>>(emptyMap())
        private set
    var settings by mutableStateOf(services.settings.settings.value)
        private set

    /** Apps and layout are in; the first real frame can be shown. */
    var ready by mutableStateOf(false)
        private set

    /** What icons look like on the home screen in use, and the one to draw for an app. */
    val shape: IconShape get() = if (settings.prism) IconShape.Plate else IconShape.Wide
    fun face(app: AppInfo): ImageBitmap = if (settings.prism) app.art.plate else app.art.tile

    val iconGrid: IconGrid by derivedStateOf { IconGrid(settings.perRow, shape) }
    val dockCapacity: Int get() = settings.perRow

    /** Lays out what is about to be shown; null until the screen has been measured. */
    internal var typesetter: Typesetter? = null

    val hint = FocusHint()
    val shelf = ShelfState(this)
    val home = HomeState(this)
    val prism = PrismState(this)

    /** The home screen in use. */
    val surface: HomeSurface get() = if (settings.prism) prism else home
    private val surfaceGlass: GlassSource get() = if (settings.prism) prism.glass else shelf.glass
    val sleepTimer = SleepTimer(scope) { if (!services.system.sleep()) services.system.openPowerMenu() }

    val overlays = mutableStateListOf<OverlayEntry>()
    val topOverlay: OverlayEntry? get() = overlays.lastOrNull { !it.closing }

    /** While true, keys go to the focused text field instead of the launcher. */
    var textInputActive by mutableStateOf(false)
        private set

    /** Told before anything that takes text appears, and after it has gone. */
    var onTyping: (Boolean) -> Unit = {}

    fun takeText(on: Boolean) {
        if (on == textInputActive) return
        textInputActive = on
        onTyping(on)
    }

    /** Whether the launcher's window is in front. Pause anything decorative when it is not. */
    var resumed by mutableStateOf(true)
        private set

    /**
     * Whether everything on screen is described to accessibility services. Compose does that many times a second for any
     * service at all, even one that only listens to buttons, and on a slow TV it costs as much as the animations do.
     */
    var described by mutableStateOf(true)

    var launchSource by mutableStateOf<LaunchSource?>(null)
        private set

    /** 0 = in its tile, 1 = fills the screen. */
    val launchProgress = Moving(0f)
    private var launchJob: Job? = null
    private var away = false

    /** The app has been asked to open; from here on only leaving it brings Home back. */
    private var started = false
    private var returning = false
    private var serial = 0
    private var lastHomePress = 0L
    private var lastBack: Long? = null

    /** Set while Settings waits for the user to press the button they want to use. Gets its key code. */
    var buttonLearner by mutableStateOf<((Int) -> Unit)?>(null)

    /** Uptime of the last remote press; the screensaver timer counts from here. */
    var lastInput by mutableStateOf(SystemClock.uptimeMillis())
        private set

    init {
        scope.launch { services.settings.settings.collect { settings = it } }
        scope.launch { services.shelf.shelves.collect { shelves = it } }
        scope.launch {
            services.apps.apps.collect { list -> if (list != null) { apps = list.associateBy { it.id }; ready = ready || services.layout.layout.value != null } }
        }
        scope.launch { services.layout.layout.collect { value -> if (value != null) { layout = value; ready = ready || apps.isNotEmpty() } } }
    }

    fun app(id: String): AppInfo? = apps[id]
    fun appForPackage(packageName: String): AppInfo? = apps.values.firstOrNull { it.packageName == packageName }

    // region Overlays

    fun open(overlay: Overlay): OverlayEntry {
        val below: GlassSource = topOverlay?.frozen ?: surfaceGlass
        val entry = OverlayEntry(overlay, serial++, below, settings.prism)
        entry.state = when (overlay) {
            is Overlay.ContextMenu -> ContextMenuState(this, entry, overlay)
            is Overlay.Folder -> FolderState(this, entry, overlay)
            Overlay.Switcher -> SwitcherState(this, entry)
            Overlay.ControlCenter -> if (settings.prism) PrismPanelState(this, entry) else ControlCenterState(this, entry)
            Overlay.Search -> SearchState(this, entry)
            is Overlay.Settings -> SettingsState(this, entry, overlay)
            Overlay.Onboarding -> OnboardingState(this, entry)
            Overlay.Optimize -> OnboardingState(this, entry, listOf(OnboardingStep.Speed))
            Overlay.Screensaver -> ScreensaverState(this, entry)
        }
        overlays += entry
        return entry
    }

    fun close(entry: OverlayEntry) {
        entry.closing = true
    }

    /** Once for each version, and only while nothing else is going on. */
    suspend fun offerToOptimize() {
        val optimizer = services.optimizer
        if (optimizer.offered || optimizer.state.first { it != OptimizerState.Unknown } != OptimizerState.Needed) return
        delay(OFFER_AFTER_MS)
        snapshotFlow { resumed && topOverlay == null && launchSource == null && surface.atRest }.first { it }
        optimizer.markOffered()
        open(Overlay.Optimize)
    }

    fun closeAll() = overlays.forEach { it.closing = true }

    internal fun remove(entry: OverlayEntry) {
        overlays -= entry
    }

    fun toggle(overlay: Overlay) {
        val top = topOverlay
        if (top?.overlay == overlay) close(top) else open(overlay)
    }

    // endregion

    // region Leaving and coming back

    /** Opens an app out of the tile at [from] (canvas px), or out of any other [image] of it. [start] may lead to a certain place in it. */
    fun launch(
        app: AppInfo, from: Rect, image: ImageBitmap = face(app), corner: Float = from.height * shape.corner, pressed: Float = 0f,
        start: () -> Boolean = { services.system.launchApp(app) },
    ) {
        if (app.id == BuiltIn.Settings) {
            open(Overlay.Settings(from))
            return
        }
        depart(LaunchSource(app.id, image, from, corner, app.art.accent, app.art.accentDeep, pressed)) {
            start().also { if (it) services.recents.record(app.id) }
        }
    }

    /** Plays or opens a Top Shelf title out of its card. */
    fun openTitle(item: ShelfItem, art: ImageBitmap?, from: Rect, corner: Float, pressed: Float = 0f, rounded: Boolean = false) {
        val app = appForPackage(item.packageName)
        val accent = app?.art?.accent ?: Color.DarkGray
        depart(LaunchSource(item.id, art, from, corner, accent, app?.art?.accentDeep ?: Color.Black, pressed, rounded, app?.let(::face))) {
            services.system.openShelfItem(item, app).also { if (it && app != null) services.recents.record(app.id) }
        }
    }

    private fun depart(source: LaunchSource, start: () -> Boolean) {
        if (launchSource != null && !returning) return
        services.system.playSound(UiSound.Select)
        launchJob?.cancel()
        launchSource = source
        started = false
        returning = false
        launchJob = scope.launch {
            launchProgress.snapTo(0f)
            launch { launchProgress.animateTo(1f, if (settings.reduceMotion) Motion.fade(160) else Motion.launch()) }
            // Start the app while the zoom is still settling, so its window is ready when the zoom ends.
            snapshotFlow { launchProgress.value }.first { it > 0.8f }
            started = true
            if (!start()) {
                comeBack()
                return@launch
            }
            // Some intents resolve to nothing visible; do not strand the user on a splash.
            delay(4_000)
            if (!away) comeBack()
        }
    }

    private suspend fun comeBack() {
        if (launchSource == null) return
        returning = true
        launchProgress.animateTo(0f, Motion.launch())
        launchSource = null
        returning = false
    }

    /** Back or Home while an icon is still growing takes it back, unless its app is already on the way. */
    private fun cancelLaunch() {
        if (started || returning) return
        launchJob?.cancel()
        launchJob = scope.launch { comeBack() }
    }

    /** Letters from a real keyboard, or the numbers of a remote, go straight into an open search; null deletes one. False if there is none. */
    fun type(text: String?): Boolean {
        val search = topOverlay?.state as? SearchState ?: return false
        if (launchSource != null) return false
        lastInput = SystemClock.uptimeMillis()
        if (text == null) search.delete() else search.type(text)
        return true
    }

    fun onPause() {
        resumed = false
        if (launchSource != null) away = true
    }

    fun onResume() {
        resumed = true
        lastInput = SystemClock.uptimeMillis()
        services.shelf.refresh()
        services.system.refresh()
        if (away) {
            away = false
            launchJob?.cancel()
            launchJob = scope.launch { comeBack() }
        }
    }

    /** The Home button in another app. A search stays open for the next result, but not for someone who wants to go Home. */
    fun onHomeFromApp() = overlays.forEach { if (it.overlay == Overlay.Search) it.closing = true }

    /** The Home button while the launcher is in front: back out one level at a time; twice quickly = App Switcher. */
    fun onHomePressed() {
        val now = SystemClock.uptimeMillis()
        val double = now - lastHomePress < DOUBLE_PRESS_MS
        lastHomePress = now
        lastInput = now
        when {
            launchSource != null && !returning -> cancelLaunch()
            topOverlay?.overlay == Overlay.Onboarding -> Unit
            double -> { closeAll(); open(Overlay.Switcher) }
            topOverlay != null -> closeAll()
            else -> surface.returnToTop()
        }
    }

    // endregion

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        lastInput = SystemClock.uptimeMillis()
        // Home takes keys again just before an app has shrunk all the way back into its icon.
        if (launchSource != null && !(returning && launchProgress.value < 0.12f)) {
            if (key == TvKey.Back && phase == KeyPhase.Click) cancelLaunch()
            return true
        }
        val move = isMove(key, phase)
        if (move) hint.moving(key)

        if (key != TvKey.Back) lastBack = null

        val top = topOverlay
        if (key == TvKey.Switcher) {
            // Not over the screens that must be answered or woken first.
            if (phase == KeyPhase.Click && top?.overlay != Overlay.Onboarding && top?.overlay != Overlay.Screensaver) toggleSwitcher()
            else if (top?.overlay == Overlay.Screensaver) top.state.onKey(key, phase)
            return true
        }
        if (key == TvKey.Back && phase == KeyPhase.Click && isSecondBack(atHome = top == null && surface.atRest)) {
            open(Overlay.Switcher)
            return true
        }
        val target = top?.state ?: surface
        if (target.onKey(key, phase)) {
            if (move) services.system.playSound(UiSound.Move)
            return true
        }
        when {
            move -> {
                if (phase == KeyPhase.Press) {
                    hint.edge()
                    services.system.playSound(UiSound.Edge)
                }
            }
            key == TvKey.Back && phase == KeyPhase.Click && top != null -> close(top)
            key == TvKey.Back && phase == KeyPhase.LongPress || key == TvKey.Menu && phase == KeyPhase.Click ->
                if (top == null || top.backdrop != OverlayBackdrop.Opaque) toggle(Overlay.ControlCenter)
            key == TvKey.PlayPause && phase == KeyPhase.Click ->
                if (services.nowPlaying.nowPlaying.value != null) services.nowPlaying.playPause()
                else if (top == null) open(Overlay.Switcher)
        }
        return true
    }

    private fun toggleSwitcher() {
        if (topOverlay?.overlay == Overlay.Switcher) closeAll() else { closeAll(); open(Overlay.Switcher) }
    }

    /** Both presses have to be on Home itself: two quick ones to get out of a menu should end there. */
    private fun isSecondBack(atHome: Boolean): Boolean {
        val now = clock()
        val second = atHome && settings.doubleBackSwitcher && lastBack?.let { now - it < DOUBLE_PRESS_MS } == true
        lastBack = if (atHome && !second) now else null
        return second
    }

    companion object {
        const val DOUBLE_PRESS_MS = 420L
        private const val OFFER_AFTER_MS = 2_500L
    }
}
