package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.design.GlassTint
import dev.orchard.launcher.design.LocalTypesetter
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.BarEntry
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.BarSide
import dev.orchard.launcher.model.BarStyle
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.model.Weather
import dev.orchard.launcher.model.carry
import dev.orchard.launcher.ui.overlay.Glyph
import dev.orchard.launcher.ui.overlay.Glyphs
import dev.orchard.launcher.ui.overlay.SleepTimer
import dev.orchard.launcher.ui.overlay.morphingPane
import dev.orchard.launcher.ui.overlay.ramp
import dev.orchard.launcher.ui.settings.PageId
import dev.orchard.launcher.ui.shelf.LocalWallClock
import dev.orchard.launcher.ui.shelf.drawSky
import dev.orchard.launcher.ui.shelf.formatTime
import java.text.SimpleDateFormat
import java.time.LocalTime
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The motion of one thing on the bar. Widths are in points and come from its text once that has been laid out. */
@Stable
internal class BarCell(val item: BarItem) {
    /** 0 = as small as it gets, 1 = unfolded with its name. */
    val open = Moving(0f)
    val press = Moving(0f)
    val presence = Moving(0f)
    val lift = Moving(0f)
    var rest by mutableFloatStateOf(BarState.CELL)
    var full by mutableFloatStateOf(BarState.CELL)
    val width: Float get() = (rest + (full - rest) * open.value) * presence.value.coerceIn(0f, 1f)
}

/** The top bar: what stands where, which of it has focus, and what it does. */
@Stable
internal class BarState(private val launcher: LauncherState, private val prism: PrismState) {
    private val services get() = launcher.services
    private val scope get() = launcher.scope
    val cells: Map<BarItem, BarCell> = BarItem.entries.associateWith(::BarCell)

    var focused by mutableStateOf<BarItem?>(null)
        private set
    private var last: BarItem? = null

    /** Picked up; directions move it instead of the focus. */
    var carried by mutableStateOf<BarItem?>(null)
        private set

    var playing by mutableStateOf<NowPlaying?>(null)
        private set
    var weather by mutableStateOf<Weather?>(null)
        private set
    var time by mutableStateOf<LocalTime?>(null)
    var network by mutableStateOf(NetworkState.Wifi)
    var sound by mutableStateOf(services.system.sound.value)
        private set
    var bluetooth by mutableStateOf(services.system.bluetooth.value)
        private set
    var memory by mutableStateOf<Pair<Int, Int>?>(null)
    var freed by mutableStateOf<Int?>(null)
        private set
    private var freeing: Job? = null

    /** What can be seen: things with nothing to say leave their place to the others. */
    val shown: List<BarEntry> by derivedStateOf {
        launcher.settings.topBar.filter {
            when (it.item) {
                BarItem.NowPlaying -> playing != null
                BarItem.Weather -> weather != null && launcher.settings.showWeather
                else -> true
            }
        }
    }

    suspend fun follow(): Unit = coroutineScope {
        launch { services.nowPlaying.nowPlaying.collect { playing = it } }
        launch { services.weather.weather.collect { weather = it } }
        launch { services.system.sound.collect { sound = it } }
        launch { services.system.bluetooth.collect { bluetooth = it } }
        snapshotFlow { shown.map { it.item } }.collect { items ->
            for ((item, cell) in cells) {
                val to = if (item in items) 1f else 0f
                if (cell.presence.targetValue != to) cell.presence.moveTo(to, Motion.reflow(), scope)
            }
            if (focused != null && focused !in items) set(items.firstOrNull())
        }
    }

    /** Focus comes up from below, at [x] points. */
    fun enter(x: Float): Boolean {
        val items = shown.ifEmpty { return false }
        last = last?.takeIf { wanted -> items.any { it.item == wanted } } ?: items.minBy { abs(centre(it.item) - x) }.item
        return true
    }

    fun focus(on: Boolean) = set(if (on) last ?: shown.firstOrNull()?.item else null)

    private fun set(item: BarItem?) {
        if (item == focused) return
        if (item == null) drop()
        focused = item
        if (item != null) last = item
        for (cell in cells.values) {
            val to = if (cell.item == item) 1f else 0f
            if (cell.open.targetValue != to) cell.open.moveTo(to, if (to == 1f) Motion.focusIn() else Motion.focusOut(), scope)
            if (to == 0f && cell.press.targetValue != 0f) cell.press.moveTo(0f, Motion.release(), scope)
        }
    }

    fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        val item = focused ?: return false
        if (isMove(key, phase)) {
            val step = when (key) { TvKey.Left -> -1; TvKey.Right -> 1; else -> 0 }
            if (carried != null) {
                if (step == 0) { drop(); return key == TvKey.Up }
                val before = launcher.settings.topBar
                val after = before.carry(item, step)
                if (after == before) return false
                services.settings.update { it.copy(topBar = after) }
                return true
            }
            if (step == 0) return false
            val at = shown.indexOfFirst { it.item == item }
            set(shown.getOrNull(at + step)?.item ?: return false)
            return true
        }
        val cell = cells.getValue(item)
        return when (key) {
            TvKey.Select -> {
                when (phase) {
                    KeyPhase.Press -> cell.press.moveTo(1f, Motion.press(), scope)
                    KeyPhase.Release -> cell.press.moveTo(0f, Motion.release(), scope)
                    KeyPhase.Click -> {
                        cell.press.moveTo(0f, Motion.release(), scope)
                        if (carried != null) drop() else activate(item)
                    }
                    KeyPhase.LongPress -> {
                        cell.press.moveTo(0f, Motion.release(), scope)
                        if (carried == null) rectOf(item)?.let { launcher.open(Overlay.ContextMenu(MenuTarget.Bar(item), it)) }
                    }
                    KeyPhase.Repeat -> Unit
                }
                true
            }
            TvKey.Back -> if (carried != null) { if (phase == KeyPhase.Click) drop(); true } else false
            else -> false
        }
    }

    fun pickUp(item: BarItem) {
        if (focused != item) return
        carried = item
        cells.getValue(item).lift.moveTo(1f, Motion.pop(), scope)
    }

    fun drop() {
        val item = carried ?: return
        carried = null
        cells.getValue(item).lift.moveTo(0f, Motion.pop(), scope)
        services.system.playSound(UiSound.Select)
    }

    private fun activate(item: BarItem) {
        val system = services.system
        system.playSound(UiSound.Select)
        when (item) {
            BarItem.Home -> prism.goHome()
            BarItem.AllApps -> if (prism.sheetOpen) prism.enterPage() else prism.openSheet()
            BarItem.Search -> launcher.open(Overlay.Search)
            BarItem.Assistant -> system.startAssistant()
            BarItem.Recents -> launcher.open(Overlay.Switcher)
            BarItem.NowPlaying -> services.nowPlaying.playPause()
            BarItem.Weather -> launcher.open(Overlay.Settings(anchor = null, page = PageId.Weather))
            BarItem.Date, BarItem.Clock, BarItem.Control -> launcher.open(Overlay.ControlCenter)
            BarItem.Network -> system.openWifiSettings()
            BarItem.Bluetooth -> system.openBluetoothSettings()
            BarItem.Sound -> system.openSoundSettings()
            BarItem.Display -> system.openDisplaySettings()
            BarItem.Memory -> freeMemory()
            BarItem.SleepTimer -> launcher.sleepTimer.longer()
            BarItem.Wallpaper -> prism.nextWallpaper()
            BarItem.Screensaver -> launcher.open(Overlay.Screensaver)
            BarItem.Settings -> launcher.open(Overlay.Settings(anchor = null))
            BarItem.Sleep -> if (!system.sleep()) system.openPowerMenu()
        }
    }

    private fun freeMemory() {
        if (freeing?.isActive == true) return
        freeing = scope.launch {
            freed = withContext(Dispatchers.Default) { services.system.freeMemory() }
            memory = withContext(Dispatchers.Default) { services.system.memory() }
            delay(FREED_MS)
            freed = null
        }
    }

    // region Where everything is, in points

    fun length(side: BarSide): Float {
        var total = 0f
        for (entry in launcher.settings.topBar) if (entry.side == side) {
            val cell = cells.getValue(entry.item)
            total += cell.width + GAP * cell.presence.value.coerceIn(0f, 1f)
        }
        return (total - GAP).coerceAtLeast(0f)
    }

    fun start(side: BarSide): Float = when (side) {
        BarSide.Left -> PrismMetrics.EDGE - OUTSET + PAD
        BarSide.Center -> (Tv.CanvasWidth - length(side)) / 2f
        BarSide.Right -> Tv.CanvasWidth - PrismMetrics.EDGE + OUTSET - PAD - length(side)
    }

    fun left(item: BarItem): Float {
        var x = Float.NaN
        var side: BarSide? = null
        for (entry in launcher.settings.topBar) {
            if (entry.side != side) { side = entry.side; x = start(entry.side) }
            if (entry.item == item) return x
            val cell = cells.getValue(entry.item)
            x += cell.width + GAP * cell.presence.value.coerceIn(0f, 1f)
        }
        return -400f
    }

    private fun centre(item: BarItem) = left(item) + cells.getValue(item).width / 2f

    fun pane(side: BarSide): Rect {
        val from = start(side) - PAD
        return Rect(Offset(from, PrismMetrics.BAR_TOP), Size(length(side) + 2 * PAD, PrismMetrics.BAR_HEIGHT))
    }

    /** In canvas px. */
    fun rectOf(item: BarItem): Rect? {
        if (shown.none { it.item == item }) return null
        val x = left(item)
        val top = PrismMetrics.BAR_TOP + PAD
        val d = prism.density
        return Rect(x * d, top * d, (x + cells.getValue(item).width) * d, (top + CELL) * d)
    }

    // endregion

    companion object {
        const val PAD = 10f
        const val CELL = PrismMetrics.BAR_HEIGHT - 2 * PAD
        private const val GAP = 4f
        private const val FREED_MS = 3_000L

        /** Round ends look further in than they are. */
        private const val OUTSET = 16f
    }
}

/** 0 -> 15 -> 30 -> ... -> 0. */
internal fun SleepTimer.longer() = set(SleepTimer.Choices.let { it[(it.indexOf(minutes) + 1) % it.size] })

/** What a thing on the bar shows: [text] always, [more] once it has focus. */
private class BarFace(val glyph: Glyph?, val text: String? = null, val more: String? = null, val sky: Weather? = null)

@Composable
internal fun PrismBar(launcher: LauncherState) {
    val prism = launcher.prism
    val bar = prism.bar
    Watch(launcher, bar)
    val density = LocalDensity.current.density
    val style = launcher.settings.barStyle
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val here = prism.strip.arrival.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = here.coerceIn(0f, 1f)
            // The page with all apps takes the bar along when it scrolls.
            translationY = ((here - 1f) * 80f - launcher.home.scroll.value * prism.sheet.value.coerceIn(0f, 1f)) * density
        }
    ) {
        when (style) {
            BarStyle.Islands -> BarSide.entries.forEach { side -> key(side) { Island(bar, side, prism) } }
            BarStyle.Bar -> {
                val whole = remember { Rect(Offset(PrismMetrics.EDGE - 16f, PrismMetrics.BAR_TOP), Size(Tv.CanvasWidth - 2 * (PrismMetrics.EDGE - 16f), PrismMetrics.BAR_HEIGHT)) }
                Box(Modifier.morphingPane { whole }.glass(RADIUS.dp, origin = { whole.topLeft * density }, tint = GlassTint.Thin, source = prism.glass, refraction = 18.dp))
            }
            BarStyle.Clear -> Unit
        }
        launcher.settings.topBar.forEach { entry -> key(entry.item) { Cell(launcher, bar, entry.item) } }
    }
}

@Composable
private fun Island(bar: BarState, side: BarSide, prism: PrismState) {
    val density = LocalDensity.current.density
    val any by remember(side) { derivedStateOf { bar.length(side) > 1f } }
    if (!any) return
    Box(
        Modifier
            .morphingPane { bar.pane(side) }
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = ramp(bar.length(side), 0f, 50f)
            }
            .glass(RADIUS.dp, origin = { bar.pane(side).topLeft * density }, tint = GlassTint.Thin, source = prism.glass, refraction = 18.dp)
    )
}

/** Keeps the time, the weather and the connection current, while the launcher is in front. */
@Composable
private fun Watch(launcher: LauncherState, bar: BarState) {
    val clock = LocalWallClock.current
    val resumed = launcher.resumed
    LaunchedEffect(resumed, clock) {
        bar.time = clock.now()
        while (resumed) {
            val now = clock.now()
            bar.time = now
            delay(60_000L - now.second * 1_000L - now.nano / 1_000_000L)
        }
    }
    LaunchedEffect(resumed) {
        var round = 0
        while (resumed) {
            bar.network = launcher.services.system.networkState()
            if (launcher.settings.showWeather && round % 4 == 0) launcher.services.weather.refresh()
            if (launcher.settings.topBar.any { it.item == BarItem.Memory }) bar.memory = withContext(Dispatchers.Default) { launcher.services.system.memory() }
            round++
            delay(15_000L)
        }
    }
}

@Composable
private fun faceOf(launcher: LauncherState, bar: BarState, item: BarItem): BarFace = when (item) {
    BarItem.Home -> BarFace(null, "Home")
    BarItem.AllApps -> BarFace(null, "Apps")
    BarItem.Search -> BarFace(Glyphs.Search, more = "Search")
    BarItem.Assistant -> BarFace(Glyphs.Microphone, more = "Assistant")
    BarItem.Recents -> BarFace(Glyphs.Recents, more = "Recent Apps")
    BarItem.NowPlaying -> BarFace(if (bar.playing?.isPlaying == true) Glyphs.Pause else Glyphs.Play, bar.playing?.title.orEmpty(), bar.playing?.artist)
    BarItem.Weather -> bar.weather.let { BarFace(null, it?.degrees(launcher.settings.usesFahrenheit).orEmpty(), it?.let { w -> "${w.title} in ${w.place}" }, sky = it) }
    BarItem.Date -> BarFace(null, remember(bar.time?.hour) { SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date()) })
    BarItem.Clock -> BarFace(
        null, bar.time?.let { formatTime(it, launcher.settings.clock24h) }.orEmpty(),
        if (launcher.settings.topBar.any { it.item == BarItem.Date }) null else remember(bar.time?.hour) { SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date()) },
    )
    BarItem.Network -> when (bar.network) {
        NetworkState.Wifi -> BarFace(Glyphs.Wifi, more = "Wi-Fi Connected")
        NetworkState.Ethernet -> BarFace(Glyphs.Ethernet, more = "Ethernet Connected")
        NetworkState.Offline -> BarFace(Glyphs.WifiOff, more = "No Internet Connection")
    }
    BarItem.Bluetooth -> bar.bluetooth.let { BarFace(Glyphs.of(it), more = it.names ?: if (it.on) "Not Connected" else "Bluetooth Is Off") }
    BarItem.Sound -> bar.sound.let { BarFace(Glyphs.of(it), more = if (it.muted) "Muted" else "Sound") }
    BarItem.Display -> BarFace(Glyphs.Display, more = "Display")
    BarItem.Memory -> BarFace(Glyphs.Memory, bar.memory?.let { (used, total) -> if (total > 0) "${used * 100 / total}%" else null }, bar.freed?.let { "$it MB Freed" } ?: "Free Up Memory")
    BarItem.SleepTimer -> launcher.sleepTimer.let { timer -> BarFace(Glyphs.Timer, if (timer.minutes == 0) null else "${timer.left} min", if (timer.minutes == 0) "Sleep Timer" else "Until Sleep") }
    BarItem.Wallpaper -> BarFace(Glyphs.Wallpaper, more = "Next Wallpaper")
    BarItem.Screensaver -> BarFace(Glyphs.Screensaver, more = "Screen Saver")
    BarItem.Control -> BarFace(Glyphs.Controls, more = "Control Panel")
    BarItem.Settings -> BarFace(Glyphs.Settings, more = "Settings")
    BarItem.Sleep -> BarFace(Glyphs.Power, more = "Sleep")
}

@Composable
private fun Cell(launcher: LauncherState, bar: BarState, item: BarItem) {
    val cell = bar.cells.getValue(item)
    val face = faceOf(launcher, bar, item)
    val typesetter = LocalTypesetter.current
    val density = LocalDensity.current.density
    val style = if (item == BarItem.Clock) ClockStyle else if (item == BarItem.Home || item == BarItem.AllApps) TabStyle else TextStyle
    val text = face.text?.takeIf { it.isNotEmpty() }?.let { remember(it, style, typesetter) { typesetter.line(it, style, 300f) } }
    val more = face.more?.let { remember(it, typesetter) { typesetter.line(it, TextStyle, 420f) } }
    val hasGlyph = face.glyph != null || face.sky != null

    // Laid out at its largest; how much of it shows is a matter of drawing.
    val textLeft = if (face.sky != null) SKY_ROOM else if (hasGlyph) GLYPH_ROOM else SIDE
    val moreLeft = textLeft + (if (text != null) text.size.width / density + 14f else 0f)
    val rest = if (text != null) textLeft + text.size.width / density + SIDE else BarState.CELL
    val full = if (more != null) moreLeft + more.size.width / density + SIDE else rest + 8f
    SideEffect {
        cell.rest = rest
        cell.full = full
    }
    Box(
        Modifier
            .zIndex(if (bar.carried == item) 1f else 0f)
            .size(full.dp, BarState.CELL.dp)
            .graphicsLayer {
                val w = cell.width * density
                translationX = bar.left(item) * density
                translationY = (PrismMetrics.BAR_TOP + BarState.PAD) * density
                val lift = cell.lift.value
                val s = (1f + 0.04f * cell.open.value + 0.12f * lift) * (1f - 0.08f * cell.press.value)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (size.width > 0) w / size.width / 2f else 0.5f, 0.5f)
                scaleX = s
                scaleY = s
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = ramp(cell.presence.value, 0.3f, 1f)
            }
            .semantics {
                contentDescription = listOfNotNull(item.title, face.text).joinToString(", ")
                selected = bar.focused == item
            }
    ) {
        Spacer(Modifier.matchParentSize().drawBehind {
            val open = cell.open.value.coerceIn(0f, 1f)
            val w = (cell.rest + (cell.full - cell.rest) * cell.open.value) * density
            if (open > 0f) drawRoundRect(TvColors.Focus, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2), alpha = open)
            if (cell.lift.value > 0f) drawRoundRect(
                launcher.prism.accentColor(), Offset(-4.dp.toPx(), -4.dp.toPx()), Size(w + 8.dp.toPx(), size.height + 8.dp.toPx()),
                CornerRadius(size.height / 2 + 4.dp.toPx()), style = Stroke(4.dp.toPx()), alpha = cell.lift.value.coerceIn(0f, 1f),
            )
            val here = when (item) {
                BarItem.Home -> 1f - launcher.prism.sheet.value.coerceIn(0f, 1f)
                BarItem.AllApps -> launcher.prism.sheet.value.coerceIn(0f, 1f)
                else -> 0f
            }
            if (here > 0f && open < 1f) drawRoundRect(Color(0x38FFFFFF), size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2), alpha = here * (1f - open))
            val color = lerp(TvColors.Label, TvColors.OnFocus, open)
            val side = GLYPH.dp.toPx()
            val inset = (BarState.CELL - GLYPH) / 2f
            if (face.sky != null) translate(8.dp.toPx(), (size.height - 44.dp.toPx()) / 2) { scoped(44.dp.toPx()) { drawSky(face.sky.sky, face.sky.night) } }
            else face.glyph?.let { glyph -> translate(inset.dp.toPx(), inset.dp.toPx()) { scoped(side) { with(glyph) { paint(color) } } } }
            text?.let { line(it, textLeft, color, 1f) }
            more?.let { line(it, moreLeft, if (text != null) lerp(color, Color.Gray, 0.35f) else color, ramp(open, 0.45f, 1f)) }
        })
    }
}

private fun DrawScope.line(text: TextLayoutResult, left: Float, color: Color, alpha: Float) {
    if (alpha > 0f) drawText(text, color, Offset(left.dp.toPx(), (size.height - text.size.height) / 2f), alpha = alpha)
}

/** Draws as if the element were a square of [side] px. */
private inline fun DrawScope.scoped(side: Float, draw: DrawScope.() -> Unit) {
    val before = drawContext.size
    drawContext.size = Size(side, side)
    draw()
    drawContext.size = before
}

private const val RADIUS = PrismMetrics.BAR_HEIGHT / 2f
private const val GLYPH = 32f
private const val GLYPH_ROOM = 54f
private const val SKY_ROOM = 64f
private const val SIDE = 20f
private val TextStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
private val TabStyle = TvType.Callout.copy(fontWeight = FontWeight.SemiBold)
private val ClockStyle = TvType.Callout.copy(fontWeight = FontWeight.Bold)
