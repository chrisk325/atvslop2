package dev.orchard.launcher.ui.settings

import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import dev.orchard.launcher.BuildConfig
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.GlassTier
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.ui.prism.SidePanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where each row of a page goes, in canvas points from the top of the list. */
class ListLayout(page: SettingsPage, private val row: Float = ROW, private val gap: Float = ROW_GAP) {
    val rowTops = FloatArray(page.rows.size)
    /** Top of each section's header text; NaN where there is none. */
    val headerTops = FloatArray(page.sections.size)
    val height: Float

    init {
        var y = 0f
        var index = 0
        page.sections.forEachIndexed { i, section ->
            if (i > 0) y += SECTION_GAP
            headerTops[i] = if (section.header != null) y.also { y += HEADER } else Float.NaN
            section.rows.forEach { _ ->
                rowTops[index++] = y
                y += row + gap
            }
            y -= gap
        }
        height = y
    }

    /** Keeps the focused row near the middle, without scrolling past either end. */
    fun scrollFor(index: Int, viewport: Float): Float {
        if (height <= viewport || index !in rowTops.indices) return 0f
        return (rowTops[index] + row / 2 - viewport / 2).coerceIn(0f, height - viewport)
    }

    companion object {
        const val ROW = 66f
        const val ROW_GAP = 12f
        const val SECTION_GAP = 38f
        const val HEADER = 46f
    }
}

@Stable
class PageEntry(val id: PageId, val serial: Int, isRoot: Boolean, private val side: Boolean, build: () -> SettingsPage) {
    val page by derivedStateOf(build)
    val layout by derivedStateOf { if (side) ListLayout(page, SidePanel.ROW, SidePanel.ROW_GAP) else ListLayout(page) }

    /** Rows come and go as settings change; the focused index stays within what is there. */
    private var wanted by mutableIntStateOf(page.rows.indexOfFirst { it.id == page.start }.coerceAtLeast(0))
    val focus: Int get() = wanted.coerceAtMost(page.rows.lastIndex)
    val focusedRow: SettingsRow? get() = page.rows.getOrNull(focus)

    /** Where the list begins and how much of it fits. */
    val top: Float get() = if (id == PageId.TopRow) 404f else 196f
    val viewport: Float get() = if (side) SidePanel.VIEWPORT else 1080f - 60f - top

    val scroll = Moving(layout.scrollFor(focus, viewport))

    /** 0 = still to the right, 1 = in place. */
    val shown = Moving(if (isRoot) 1f else 0f)
    var leaving by mutableStateOf(false)

    fun focusOn(index: Int): Boolean {
        if (index !in page.rows.indices || index == focus) return false
        wanted = index
        return true
    }
}

private class SystemStatus(
    val isDefault: Boolean = false,
    val homeServiceOn: Boolean = false,
    val memory: Pair<Int, Int> = 0 to 0,
    val deviceName: String = "",
)

@Stable
class SettingsState(val launcher: LauncherState, val entry: OverlayEntry, val overlay: Overlay.Settings) : KeyTarget {
    /** The tile this grew out of, or where that tile has gone since: a new icon size or Dock moves it. Null if it is out of sight. */
    fun tile(): Rect? = Snapshot.withoutReadObservation {
        if (overlay.anchor != null && entry.closing && entry.presence.value == 1f) launcher.surface.rectOf(BuiltIn.Settings) else overlay.anchor
    }

    private val system = launcher.services.system

    private var status by mutableStateOf(SystemStatus())
    private var titlesAllowed by mutableStateOf(launcher.services.shelf.hasAccess.value)
    private var smartTube by mutableStateOf(launcher.services.shelf.smartTube.value)
    private var freed by mutableStateOf<Int?>(null)
    private var weather by mutableStateOf(launcher.services.weather.weather.value)
    private var optimizer by mutableStateOf(launcher.services.optimizer.state.value)

    /** The user is typing the name of a city. */
    var typing by mutableStateOf(false)
        private set
    private var cities by mutableStateOf<CitySearch?>(null)
    private var searching: Job? = null
    private val listening get() = launcher.buttonLearner != null
    private var calledOff = false

    /** The glass being drawn right now; the screen fills it in. */
    var glassInUse by mutableStateOf(GlassTier.Frosted)

    private val sortedApps by derivedStateOf { launcher.apps.values.sortedBy { it.label.lowercase() } }

    private val facts by derivedStateOf {
        SettingsFacts(
            settings = launcher.settings,
            layout = launcher.layout,
            apps = sortedApps,
            publishers = launcher.shelves.keys,
            titlesAllowed = titlesAllowed,
            isDefault = status.isDefault,
            homeServiceOn = status.homeServiceOn,
            glassInUse = glassInUse,
            wallpapers = launcher.services.artwork.wallpapers,
            usedMb = status.memory.first,
            totalMb = status.memory.second,
            freedMb = freed,
            device = DeviceFacts(
                name = status.deviceName,
                model = Build.MODEL,
                android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown",
                version = BuildConfig.VERSION_NAME,
            ),
            listening = listening,
            smartTube = smartTube,
            weather = weather,
            cities = cities,
            optimizer = optimizer,
        )
    }

    private var serial = 0
    val pages = mutableStateListOf(newPage(PageId.Root)).apply {
        overlay.page?.takeIf { it != PageId.Root }?.let { add(newPage(it).also { page -> page.shown.snapTo(1f) }) }
    }
    val top: PageEntry get() = pages.last { !it.leaving }
    val dock = DockEditor(launcher)

    /** The Dock preview above the list has focus instead of a row. */
    val inDock: Boolean get() = !entry.prism && top.id == PageId.TopRow && dock.focused

    var pressed by mutableStateOf(false)
        private set

    private fun newPage(id: PageId) = PageEntry(id, serial++, isRoot = id == PageId.Root, side = entry.prism) { SettingsPages.build(id, facts) }

    /** Things that may have changed while the user was in one of Android's screens. Each is a call to another process. */
    suspend fun recheck() {
        status = withContext(Dispatchers.Default) {
            SystemStatus(system.isDefaultLauncher(), system.isHomeServiceEnabled(), system.memory(), system.deviceName())
        }
    }

    suspend fun followAccess(): Nothing = launcher.services.shelf.hasAccess.collect { titlesAllowed = it }
    suspend fun followWeather(): Nothing = launcher.services.weather.weather.collect { weather = it }
    suspend fun followOptimizer(): Nothing = launcher.services.optimizer.state.collect { optimizer = it }
    suspend fun followSmartTube(): Nothing = launcher.services.shelf.smartTube.collect { smartTube = it }

    /** An empty [name] calls it off. */
    fun findCity(name: String) {
        if (!typing) return
        typing = false
        launcher.takeText(false)
        val text = name.trim()
        if (text.isEmpty()) return
        searching?.cancel()
        cities = CitySearch(text)
        searching = launcher.scope.launch {
            val found = launcher.services.weather.search(text)
            cities = CitySearch(text, found, failed = found == null)
            val first = found?.firstOrNull() ?: return@launch
            val page = top
            if (page.id == PageId.Weather && page.focusOn(page.page.rows.indexOfFirst { (it.action as? SettingsAction.WeatherIn)?.place == first })) follow(page)
        }
    }

    /** How far other pages have pushed [page] aside. Read while drawing. */
    fun covered(page: PageEntry): Float {
        var most = 0f
        for (i in pages.indexOf(page) + 1..pages.lastIndex) most = maxOf(most, pages[i].shown.value)
        return most
    }

    private fun push(id: PageId) {
        val page = newPage(id)
        if (id == PageId.TopRow) dock.reset()
        pages += page
        launcher.scope.launch { page.shown.animateTo(1f, Motion.scroll()) }
    }

    private fun pop() {
        val page = top
        page.leaving = true
        if (page.id == PageId.Weather) {
            searching?.cancel()
            cities = null
        }
        launcher.scope.launch {
            page.shown.animateTo(0f, Motion.scroll())
            pages -= page
        }
    }

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (phase == KeyPhase.Release) pressed = false
        if (listening && phase == KeyPhase.Press) {
            // Only the buttons nobody can spare arrive here; any of them calls it off, and does nothing else.
            launcher.buttonLearner = null
            calledOff = true
        }
        if (calledOff) {
            if (phase == KeyPhase.Release) calledOff = false
            return true
        }
        if (inDock) {
            val used = dock.onKey(key, phase)
            if (used || key != TvKey.Back) return used
        }
        return when {
            isMove(key, phase) -> when (key) {
                TvKey.Up -> move(-1) || phase == KeyPhase.Press && top.id == PageId.TopRow && !entry.prism && dock.enter()
                TvKey.Down -> move(1)
                else -> false
            }
            key == TvKey.Select -> {
                when (phase) {
                    KeyPhase.Press -> pressed = top.focusedRow?.action != null
                    KeyPhase.Click -> top.focusedRow?.action?.let(::perform)
                    else -> Unit
                }
                true
            }
            key == TvKey.Back && phase == KeyPhase.Click && pages.count { !it.leaving } > 1 -> {
                pop()
                true
            }
            else -> false
        }
    }

    private fun move(step: Int): Boolean {
        val page = top
        if (!page.focusOn(page.focus + step)) return false
        pressed = false
        follow(page)
        return true
    }

    private fun follow(page: PageEntry) = page.scroll.moveTo(page.layout.scrollFor(page.focus, page.viewport), Motion.scroll(), launcher.scope)

    private fun perform(action: SettingsAction) {
        val before = launcher.settings
        val layoutBefore = launcher.layout
        when (action) {
            is SettingsAction.Open -> push(action.page)
            is SettingsAction.Toggle, is SettingsAction.Columns, is SettingsAction.Wear, is SettingsAction.Light,
            is SettingsAction.OnBar, is SettingsAction.BarBackground, SettingsAction.ResetBar, is SettingsAction.Glass, is SettingsAction.Background, is SettingsAction.Blur, is SettingsAction.Degrees, is SettingsAction.WeatherIn,
            is SettingsAction.ScreensaverAfter, is SettingsAction.ToggleTitles, SettingsAction.ForgetButton ->
                if (before.after(action) != before) launcher.services.settings.update { it.after(action) }
            is SettingsAction.ToggleDock, is SettingsAction.ToggleHidden ->
                if (layoutBefore.after(action, launcher.dockCapacity) !== layoutBefore) {
                    launcher.services.layout.update { it.after(action, launcher.dockCapacity) }
                } else {
                    dock.refuse()
                    system.playSound(UiSound.Edge)
                    return
                }
            SettingsAction.ArrangeApps -> {
                val first = launcher.layout.grid.firstOrNull()?.key ?: launcher.layout.dock.firstOrNull() ?: return
                launcher.closeAll()
                launcher.surface.beginEditing(first)
            }
            SettingsAction.ResetLayout -> {
                launcher.services.layout.reset()
                pop()
            }
            SettingsAction.GoBack -> pop()
            SettingsAction.LearnButton -> launcher.buttonLearner = { code ->
                launcher.buttonLearner = null
                launcher.services.settings.update { it.copy(switcherButton = code) }
                system.playSound(UiSound.Select)
            }
            SettingsAction.FindCity -> {
                launcher.takeText(true)
                typing = true
            }
            SettingsAction.Optimize -> launcher.services.optimizer.start()
            SettingsAction.AllowTitles -> system.requestTvListingsPermission()
            is SettingsAction.OpenStore -> system.openStore(action.packageName)
            SettingsAction.SetAsDefault -> if (status.isDefault) system.openSystemSettings() else system.requestDefaultLauncher()
            SettingsAction.HomeTakeover ->
                if (status.homeServiceOn) launcher.services.settings.update { it.after(SettingsAction.Toggle(Flag.HomeButton)) }
                else system.openAccessibilitySettings()
            SettingsAction.OwnAppInfo -> system.appDetails(BuildConfig.APPLICATION_ID)
            SettingsAction.PreviewScreensaver -> launcher.open(Overlay.Screensaver)
            SettingsAction.FreeMemory -> launcher.scope.launch {
                freed = withContext(Dispatchers.Default) { system.freeMemory() }
                recheck()
            }
            SettingsAction.AndroidSettings -> system.openSystemSettings()
        }
        system.playSound(UiSound.Select)
    }
}
