package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.ui.overlay.Glyph
import dev.orchard.launcher.ui.overlay.GlyphIcon
import dev.orchard.launcher.ui.overlay.Glyphs
import dev.orchard.launcher.ui.overlay.RoundedImage
import dev.orchard.launcher.ui.overlay.at
import dev.orchard.launcher.ui.overlay.dateText
import dev.orchard.launcher.ui.overlay.morphingPane
import dev.orchard.launcher.ui.overlay.ramp
import dev.orchard.launcher.ui.overlay.rememberMinute
import dev.orchard.launcher.ui.overlay.times
import dev.orchard.launcher.ui.shelf.drawSky
import dev.orchard.launcher.ui.shelf.formatTime
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything in the Control Panel that can have focus. */
enum class PanelTile {
    Network, Bluetooth, Sound, Display,
    Recents, Search, Wallpaper, Screensaver,
    Timer, Sleep, Android, Settings,
    Volume, Memory, Previous, PlayPause, Next,
}

/** Where things are in the panel, in points from its top left corner. */
internal object PanelLayout {
    const val RADIUS = 62f
    private const val PAD = 34f
    private const val GAP = 20f
    private const val SIDE = 360f
    private const val CELL_W = 176f
    private const val CELL_H = 134f
    private const val GRID = PAD + SIDE + GAP
    private const val GRID_W = 4 * CELL_W + 3 * GAP
    private const val SLIDER_H = 96f
    const val WIDTH = GRID + GRID_W + PAD
    const val HEIGHT = 2 * PAD + 3 * CELL_H + 3 * GAP + SLIDER_H
    private const val INNER = HEIGHT - 2 * PAD

    val clock = Rect(Offset(PAD, PAD), Size(SIDE, 176f))
    private val memory = Rect(Offset(PAD, clock.bottom + GAP), Size(SIDE, 112f))
    val media = Rect(Offset(PAD, memory.bottom + GAP), Size(SIDE, INNER - clock.height - memory.height - 2 * GAP))

    private fun cell(index: Int) = Rect(Offset(GRID + index % 4 * (CELL_W + GAP), PAD + index / 4 * (CELL_H + GAP)), Size(CELL_W, CELL_H))
    private fun button(index: Int) = Rect(Offset(media.center.x - 36f + (index - 1) * 104f, media.bottom - 88f), Size(72f, 72f))

    private val places = PanelTile.entries.associateWith { tile ->
        when (tile) {
            PanelTile.Volume -> Rect(Offset(GRID, PAD + 3 * (CELL_H + GAP)), Size(GRID_W, SLIDER_H))
            PanelTile.Memory -> memory
            PanelTile.Previous -> button(0)
            PanelTile.PlayPause -> button(1)
            PanelTile.Next -> button(2)
            else -> cell(tile.ordinal)
        }
    }

    fun of(tile: PanelTile): Rect = places.getValue(tile)
    val place = Rect(Offset((Tv.CanvasWidth - WIDTH) / 2f, 138f), Size(WIDTH, HEIGHT))
}

/** Prism's Control Center. It grows out of its button on the top bar. */
@Stable
class PrismPanelState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    private val system get() = launcher.services.system

    var focus by mutableStateOf(PanelTile.Network)
        private set
    var pressed by mutableStateOf<PanelTile?>(null)
        private set
    var memory by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var freed by mutableStateOf<Int?>(null)
        private set
    /** Shown at once when it is changed here; otherwise it follows the TV. */
    var volume by mutableStateOf(system.sound.value.level)
        internal set
    val network: NetworkState = system.networkState()
    private var cleaning = false

    /** The highlight that flows from one to the next. */
    internal val glider = Glider()

    /** In points. */
    internal val origin: Rect? = launcher.prism.run { bar.rectOf(BarItem.Control)?.takeIf { !sheetOpen }?.times(1f / density) }

    private val present: List<PanelTile>
        get() = PanelTile.entries.filter {
            when (it) {
                PanelTile.Previous, PanelTile.PlayPause, PanelTile.Next -> launcher.services.nowPlaying.nowPlaying.value != null
                PanelTile.Volume -> volume != null
                else -> true
            }
        }

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (isMove(key, phase)) {
            if (focus == PanelTile.Volume && (key == TvKey.Left || key == TvKey.Right)) {
                volume = system.changeVolume(if (key == TvKey.Right) 1 else -1)
                return true
            }
            focus = next(key) ?: return false
            return true
        }
        if (key != TvKey.Select) return false
        when (phase) {
            KeyPhase.Press -> pressed = focus
            KeyPhase.Release -> pressed = null
            KeyPhase.Click -> activate(focus)
            else -> Unit
        }
        return true
    }

    /** The nearest thing that way, preferring what lies straight ahead. */
    private fun next(key: TvKey): PanelTile? {
        val from = PanelLayout.of(focus)
        val sideways = key == TvKey.Left || key == TvKey.Right
        return present.filter { it != focus }.mapNotNull { tile ->
            val to = PanelLayout.of(tile)
            val ahead = when (key) {
                TvKey.Left -> from.left - to.right
                TvKey.Right -> to.left - from.right
                TvKey.Up -> from.top - to.bottom
                else -> to.top - from.bottom
            }
            if (ahead < 0f) return@mapNotNull null
            val apart = if (sideways) maxOf(to.top - from.bottom, from.top - to.bottom, 0f) else maxOf(to.left - from.right, from.left - to.right, 0f)
            // Up and down stay within their column, or the grid would lead into the cards beside it.
            if (!sideways && apart > 0f) return@mapNotNull null
            val off = if (sideways) abs(to.center.y - from.center.y) else abs(to.center.x - from.center.x)
            tile to ahead + apart * 4f + off * 0.35f
        }.minByOrNull { it.second }?.first
    }

    private fun activate(tile: PanelTile) {
        system.playSound(UiSound.Select)
        when (tile) {
            PanelTile.Network -> leave { system.openWifiSettings() }
            PanelTile.Bluetooth -> leave { system.openBluetoothSettings() }
            PanelTile.Sound -> leave { system.openSoundSettings() }
            PanelTile.Display -> leave { system.openDisplaySettings() }
            PanelTile.Recents -> leave { launcher.open(Overlay.Switcher) }
            PanelTile.Search -> leave { launcher.open(Overlay.Search) }
            PanelTile.Wallpaper -> launcher.prism.nextWallpaper()
            PanelTile.Screensaver -> leave { launcher.open(Overlay.Screensaver) }
            PanelTile.Timer -> launcher.sleepTimer.longer()
            PanelTile.Sleep -> leave { if (!system.sleep()) system.openPowerMenu() }
            PanelTile.Android -> leave { system.openSystemSettings() }
            PanelTile.Settings -> leave { launcher.open(Overlay.Settings(anchor = null)) }
            PanelTile.Volume -> Unit
            PanelTile.Memory -> launcher.scope.launch { freeMemory() }
            PanelTile.Previous -> launcher.services.nowPlaying.previous()
            PanelTile.PlayPause -> launcher.services.nowPlaying.playPause()
            PanelTile.Next -> launcher.services.nowPlaying.next()
        }
    }

    private fun leave(action: () -> Unit) {
        launcher.close(entry)
        action()
    }

    internal suspend fun measure() {
        memory = withContext(Dispatchers.Default) { system.memory() }
    }

    /** What was playing has stopped: its buttons are gone, and focus with them. */
    internal fun repair() {
        if (focus !in present) focus = PanelTile.Memory
    }

    private suspend fun freeMemory() {
        if (cleaning) return
        cleaning = true
        freed = withContext(Dispatchers.Default) { system.freeMemory() }
        measure()
        cleaning = false
    }
}

@Composable
fun PrismPanel(state: PrismPanelState) {
    val launcher = state.launcher
    val density = LocalDensity.current.density
    val playing by launcher.services.nowPlaying.nowPlaying.collectAsState()
    LaunchedEffect(state) { state.measure() }
    LaunchedEffect(playing == null) { state.repair() }
    val presence = state.entry.presence
    val calm = launcher.settings.reduceMotion
    val from = remember {
        state.origin ?: Rect(Offset(PanelLayout.place.center.x - 120f, PanelLayout.place.top - 60f), Size(240f, 56f))
    }
    val lag = remember { Moving(0f) }
    LaunchedEffect(state.entry.closing) { lag.animateTo(if (state.entry.closing) 0f else 1f, if (state.entry.closing || calm) Motion.panelOut() else Motion.jelly()) }

    /** Its height follows its width a moment later, which makes the pane wobble like a drop. */
    fun pane(): Rect {
        if (calm) return PanelLayout.place
        val wide = lerp(from, PanelLayout.place, presence.value)
        val high = lerp(from, PanelLayout.place, lag.value)
        return Rect(wide.left, high.top, maxOf(wide.right, wide.left + 40f), maxOf(high.bottom, high.top + 40f))
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .morphingPane(::pane)
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(presence.value, 0f, 0.22f)
                }
                .glass(PanelLayout.RADIUS.dp, origin = { pane().topLeft * density }, tint = PanelTint, refraction = 26.dp)
        ) {
            Box(
                Modifier.align(Alignment.Center).requiredSize(PanelLayout.WIDTH.dp, PanelLayout.HEIGHT.dp).graphicsLayer {
                    val p = presence.value
                    val s = 0.72f + 0.28f * p
                    if (!calm) { scaleX = s; scaleY = s }
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(p, 0.3f, 0.85f)
                }
            ) {
                val scope = rememberCoroutineScope()
                LaunchedEffect(state.focus) { state.glider.moveTo(PanelLayout.of(state.focus), scope, calm) }
                val press = remember { Moving(0f) }
                val down = state.pressed != null
                LaunchedEffect(down) { press.animateTo(if (down) 1f else 0f, if (down) Motion.press() else Motion.release()) }
                PanelTile.entries.forEach { tile -> if (tile !in Buttons || playing != null) Plate(state, tile) }
                MediaPlate()
                Spacer(Modifier.matchParentSize().graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(presence.value, 0.55f, 1f)
                }.drawBehind { drawGlide(state.glider, radiusOf(state.focus), launcher.prism.accentColor(), press.value) })
                ClockCard(state)
                MemoryCard(state)
                MediaCard(state, playing)
                Tiles(state)
                VolumeCard(state)
            }
        }
    }
}

internal val PanelTint = Color(0x8015161C)
private val CardFill = Color(0x1AFFFFFF)

@Composable
private fun ClockCard(state: PrismPanelState) {
    val launcher = state.launcher
    val now by rememberMinute()
    val weather by launcher.services.weather.weather.collectAsState()
    Box(Modifier.at(PanelLayout.clock)) {
        Column(Modifier.offset(8.dp, 0.dp)) {
            TvText(formatTime(now, launcher.settings.clock24h), TimeStyle)
            TvText(dateText(), TvType.Caption1, color = { Color(0xD9FFFFFF) })
            TvText(remember { launcher.services.system.deviceName() }, TvType.Caption2, Modifier.width(330.dp), color = { TvColors.SecondaryLabel })
        }
        weather?.takeIf { launcher.settings.showWeather }?.let { sky ->
            Column(Modifier.align(Alignment.TopEnd).offset((-8).dp, 10.dp), horizontalAlignment = Alignment.End) {
                Spacer(Modifier.size(56.dp).drawBehind { drawSky(sky.sky, sky.night) })
                TvText(sky.degrees(launcher.settings.usesFahrenheit), TvType.Callout)
            }
        }
    }
}

private val Buttons = setOf(PanelTile.Previous, PanelTile.PlayPause, PanelTile.Next)
private fun radiusOf(tile: PanelTile) = if (tile in Buttons) 36f else 34f

/** 0..1: tiles fall into place one after another, from the corner the panel grows out of. */
private fun PrismPanelState.arrival(place: Rect): Float {
    val late = ((PanelLayout.WIDTH - place.center.x) + place.center.y) / (PanelLayout.WIDTH + PanelLayout.HEIGHT) * 0.5f
    return ((entry.presence.value - late) / (1f - late)).coerceAtLeast(0f)
}

private fun GraphicsLayerScope.arriving(here: Float) {
    val s = 0.7f + 0.3f * here
    scaleX = s
    scaleY = s
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = here.coerceIn(0f, 1f)
}

/** What a tile stands on while it does not have the focus. */
@Composable
private fun Plate(state: PrismPanelState, tile: PanelTile) {
    if (tile in Buttons) return
    val place = PanelLayout.of(tile)
    Spacer(Modifier.at(place).graphicsLayer { arriving(state.arrival(place)) }.drawBehind { drawRoundRect(CardFill, cornerRadius = CornerRadius(34.dp.toPx())) })
}

@Composable
private fun MediaPlate() = Spacer(Modifier.at(PanelLayout.media).drawBehind { drawRoundRect(CardFill, cornerRadius = CornerRadius(34.dp.toPx())) })

/** What stands on a tile. Its text turns dark as the highlight passes below it. */
@Composable
private fun Surface(state: PrismPanelState, tile: PanelTile, description: String, content: @Composable BoxScope.(focus: () -> Float) -> Unit) {
    val focused = state.focus == tile
    val pressed = state.pressed == tile
    val press = remember { Moving(0f) }
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    val place = PanelLayout.of(tile)
    val shown = remember { { state.glider.cover(place) } }
    Box(
        Modifier.at(place).graphicsLayer {
            arriving(state.arrival(place))
            val s = 1f - 0.07f * press.value
            scaleX *= s
            scaleY *= s
        }.semantics(mergeDescendants = true) {
            contentDescription = description
            selected = focused
        }
    ) { content(shown) }
}

private fun on(focus: () -> Float, resting: Color = TvColors.Label, focused: Color = TvColors.OnFocus) = ColorProducer { lerp(resting, focused, focus()) }

@Composable
private fun Tiles(state: PrismPanelState) {
    val timer = state.launcher.sleepTimer
    val bluetooth by state.launcher.services.system.bluetooth.collectAsState()
    val sound by state.launcher.services.system.sound.collectAsState()
    val offline = state.network == NetworkState.Offline
    val glyph = when (state.network) {
        NetworkState.Wifi -> Glyphs.Wifi
        NetworkState.Ethernet -> Glyphs.Ethernet
        NetworkState.Offline -> Glyphs.WifiOff
    }
    Tile(state, PanelTile.Network, glyph, if (state.network == NetworkState.Ethernet) "Ethernet" else "Wi-Fi", if (offline) null else TvColors.Blue)
    Tile(state, PanelTile.Bluetooth, Glyphs.of(bluetooth), "Bluetooth", if (bluetooth.connected) TvColors.Blue else null, status = bluetooth.names)
    Tile(state, PanelTile.Sound, Glyphs.of(sound), if (sound.muted) "Muted" else "Sound", if (sound.muted) null else Color(0xFFFF5E8A))
    Tile(state, PanelTile.Display, Glyphs.Display, "Display", TvColors.Teal)
    Tile(state, PanelTile.Recents, Glyphs.Recents, "Recent Apps", TvColors.Indigo)
    Tile(state, PanelTile.Search, Glyphs.Search, "Search", null)
    Tile(state, PanelTile.Wallpaper, Glyphs.Wallpaper, "Wallpaper", TvColors.Green)
    Tile(state, PanelTile.Screensaver, Glyphs.Screensaver, "Screen Saver", null)
    Tile(state, PanelTile.Timer, Glyphs.Timer, if (timer.minutes == 0) "Sleep Timer" else "${timer.left} min", if (timer.minutes == 0) null else TvColors.Orange)
    Tile(state, PanelTile.Sleep, Glyphs.Power, "Sleep", TvColors.Red)
    Tile(state, PanelTile.Android, Glyphs.Open, "Android", null)
    Tile(state, PanelTile.Settings, Glyphs.Settings, "Settings", null)
}

@Composable
private fun Tile(
    state: PrismPanelState, tile: PanelTile, glyph: Glyph, label: String, color: Color?,
    /** Takes the place of the label, on two lines if it needs them. */
    status: String? = null,
) {
    val hop = remember { Moving(0f) }
    val focused = state.focus == tile
    LaunchedEffect(focused) { if (focused) hop.animateTo(0f, Motion.jelly(), initialVelocity = 2.4f) }
    Surface(state, tile, listOfNotNull(label, status).joinToString(", ")) { focus ->
        Box(
            Modifier.offset(18.dp, 16.dp).size(60.dp).graphicsLayer {
                val s = 1f + hop.value
                scaleX = s
                scaleY = s
            }.drawBehind { drawCircle(color ?: lerp(Color(0x29FFFFFF), Color(0xFF3A3A42), focus())) },
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(glyph, 34.dp) }
        if (status == null) TvText(label, TileStyle, Modifier.align(Alignment.BottomStart).offset(20.dp, (-14).dp).width(150.dp), color = on(focus))
        else Box(Modifier.align(Alignment.BottomStart).offset(18.dp, (-7).dp).size(150.dp, 50.dp), contentAlignment = Alignment.CenterStart) {
            TvText(status, NameStyle, color = on(focus), maxLines = 2)
        }
    }
}

@Composable
private fun VolumeCard(state: PrismPanelState) {
    val sound by state.launcher.services.system.sound.collectAsState()
    LaunchedEffect(sound) { state.volume = sound.level }
    val volume = state.volume
    val level = remember { Moving(volume ?: 0f) }
    LaunchedEffect(volume) { level.animateTo(volume ?: 0f, Motion.reflow()) }
    val accent = state.launcher.prism::accentColor
    Surface(state, PanelTile.Volume, "Volume") { focus ->
        // The card itself is the slider, as on a phone.
        Spacer(Modifier.matchParentSize().drawBehind {
            val round = CornerRadius(34.dp.toPx())
            val inset = 10.dp.toPx()
            val track = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawRoundRect(lerp(Color(0x14FFFFFF), Color(0x1F000000), focus()), Offset(inset, inset), track, round)
            val w = (track.width * level.value.coerceIn(0f, 1f)).coerceAtLeast(track.height)
            if (volume != null) drawRoundRect(lerp(Color(0x52FFFFFF), lerp(accent(), Color.Black, 0.12f), focus()), Offset(inset, inset), Size(w, track.height), round)
        })
        GlyphIcon(Glyphs.of(sound), 38.dp, Modifier.align(Alignment.CenterStart).offset(30.dp), color = on(focus))
        TvText(
            if (volume == null) "Volume is set on your sound system" else "Volume", TileStyle, Modifier.align(Alignment.CenterStart).offset(84.dp), color = on(focus),
        )
        if (volume != null) TvText(if (sound.muted) "Muted" else "${(volume * 100).toInt()}%", TileStyle, Modifier.align(Alignment.CenterEnd).offset((-34).dp), color = on(focus))
    }
}

@Composable
private fun MemoryCard(state: PrismPanelState) {
    val memory = state.memory
    val used = remember { Moving(0f) }
    LaunchedEffect(memory) { if (memory != null && memory.second > 0) used.animateTo(memory.first / memory.second.toFloat(), Motion.scroll()) }
    Surface(state, PanelTile.Memory, "Free Up Memory") { focus ->
        Spacer(Modifier.offset(20.dp, 20.dp).size(72.dp).drawBehind {
            val line = 9.dp.toPx()
            val arc = Size(size.width - line, size.height - line)
            val corner = Offset(line / 2, line / 2)
            drawArc(lerp(Color(0x33FFFFFF), Color(0x24000000), focus()), 0f, 360f, false, corner, arc, style = Stroke(line))
            drawArc(
                lerp(TvColors.Green, TvColors.Orange, ramp(used.value, 0.6f, 0.9f)), -90f, 360f * used.value.coerceIn(0f, 1f), false, corner, arc,
                style = Stroke(line, cap = StrokeCap.Round),
            )
        })
        Column(Modifier.align(Alignment.CenterStart).offset(112.dp).width(236.dp)) {
            TvText(state.freed?.let { if (it > 0) "$it MB Freed" else "Nothing to Free" } ?: "Free Up Memory", TileStyle, color = on(focus))
            TvText(
                if (memory == null) "" else String.format(Locale.getDefault(), "%.1f of %.1f GB", memory.first / 1024f, memory.second / 1024f),
                TvType.Caption2, color = on(focus, TvColors.SecondaryLabel, TvColors.OnFocusSecondary),
            )
        }
    }
}

@Composable
private fun MediaCard(state: PrismPanelState, playing: NowPlaying?) {
    val place = PanelLayout.media
    val picture = remember(playing?.artwork) { playing?.artwork?.let(::RoundedImage) }
    Box(Modifier.at(place)) {
        if (playing == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                GlyphIcon(Glyphs.Play, 40.dp, color = { TvColors.TertiaryLabel })
                TvText("Nothing Playing", TvType.Caption2, Modifier.offset(y = 8.dp), color = { TvColors.SecondaryLabel })
            }
            return@Box
        }
        Spacer(Modifier.offset(20.dp, 20.dp).size(76.dp).drawBehind {
            if (picture != null) with(picture) { draw(18.dp.toPx()) } else drawRoundRect(TvColors.FillStrong, cornerRadius = CornerRadius(18.dp.toPx()))
        })
        Column(Modifier.offset(112.dp, 24.dp).width((place.width - 130f).dp)) {
            TvText(playing.title, TileStyle)
            TvText(playing.artist ?: state.launcher.appForPackage(playing.packageName)?.label.orEmpty(), TvType.Caption2, color = { TvColors.SecondaryLabel })
        }
    }
    if (playing == null) return
    MediaButton(state, PanelTile.Previous, Glyphs.Previous, "Previous")
    MediaButton(state, PanelTile.PlayPause, if (playing.isPlaying) Glyphs.Pause else Glyphs.Play, if (playing.isPlaying) "Pause" else "Play")
    MediaButton(state, PanelTile.Next, Glyphs.Next, "Next")
}

@Composable
private fun MediaButton(state: PrismPanelState, tile: PanelTile, glyph: Glyph, label: String) {
    Surface(state, tile, label) { focus ->
        GlyphIcon(glyph, 36.dp, Modifier.align(Alignment.Center), color = on(focus))
    }
}

private val TimeStyle = TvType.Title1.copy(fontSize = 84.sp, lineHeight = 94.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)
private val TileStyle = TvType.Caption2.copy(fontWeight = FontWeight.SemiBold)
private val NameStyle = TileStyle.copy(fontSize = 19.sp, lineHeight = 23.sp)
