package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.GlassTint
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.MovingRect
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.NetworkState
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.ui.shelf.formatTime
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything in Control Center that can have focus. */
enum class Control { Sleep, Network, Bluetooth, Sound, Search, Screensaver, Timer, Settings, Memory, Previous, PlayPause, Next }

/** Control Center: quick actions, memory, what is playing, and the sleep timer. */
@Stable
class ControlCenterState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    private val system get() = launcher.services.system

    var focus by mutableStateOf(Control.Sleep)
        private set
    var pressed by mutableStateOf<Control?>(null)
        private set

    /** Used and total MB; null until first measured. */
    var memory by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** MB won back by the last clean-up. */
    var freed by mutableStateOf<Int?>(null)
        private set
    private var cleaning = false

    /** Where focus came down from into the full-width memory row; going up again returns there. */
    private var above = Control.Search

    /** The sleep timer page, while it is open. */
    internal var timerMenu by mutableStateOf<MenuStack?>(null)
        private set
    val network: NetworkState = system.networkState()

    private val rows: List<List<Control>>
        get() = listOfNotNull(
            listOf(Control.Sleep, Control.Network),
            listOf(Control.Bluetooth, Control.Sound),
            listOf(Control.Search, Control.Screensaver, Control.Timer, Control.Settings),
            listOf(Control.Memory),
            if (launcher.services.nowPlaying.nowPlaying.value != null) listOf(Control.Previous, Control.PlayPause, Control.Next) else null,
        )

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        timerMenu?.let { menu ->
            if (menu.onKey(key, phase)) return true
            if (key == TvKey.Back && phase == KeyPhase.Click || key == TvKey.Left && isMove(key, phase)) {
                timerMenu = null
                return true
            }
            return false
        }
        if (isMove(key, phase)) return move(key)
        if (key != TvKey.Select) return false
        when (phase) {
            KeyPhase.Press -> pressed = focus
            KeyPhase.Release -> pressed = null
            KeyPhase.Click -> activate(focus)
            else -> Unit
        }
        return true
    }

    private fun move(key: TvKey): Boolean {
        val rows = rows
        val row = rows.indexOfFirst { focus in it }
        if (row < 0) {
            focus = Control.Memory
            return true
        }
        val line = rows[row]
        focus = when (key) {
            TvKey.Left -> line.getOrNull(line.indexOf(focus) - 1)
            TvKey.Right -> line.getOrNull(line.indexOf(focus) + 1)
            TvKey.Up -> if (focus == Control.Memory) above else rows.getOrNull(row - 1)?.minByOrNull { ControlLayout.of(it).horizontalGapTo(ControlLayout.of(focus).center.x) }
            // Into the player from above: play/pause. Elsewhere the control starting at the same edge.
            else -> rows.getOrNull(row + 1)?.let { next ->
                next.find { it == Control.PlayPause } ?: next.minByOrNull { if (ControlLayout.of(it).width > ControlLayout.of(focus).width) 0f else abs(ControlLayout.of(it).left - ControlLayout.of(focus).left) }
            }
        }?.also { if (it == Control.Memory && key == TvKey.Down) above = focus } ?: return false
        return true
    }

    private fun activate(control: Control) {
        system.playSound(UiSound.Select)
        when (control) {
            Control.Sleep -> leave { if (!system.sleep()) system.openPowerMenu() }
            Control.Network -> leave { system.openWifiSettings() }
            Control.Bluetooth -> leave { system.openBluetoothSettings() }
            Control.Sound -> leave { system.openSoundSettings() }
            Control.Search -> leave { launcher.open(Overlay.Search) }
            Control.Screensaver -> leave { launcher.open(Overlay.Screensaver) }
            Control.Settings -> leave { launcher.open(Overlay.Settings(anchor = null)) }
            Control.Timer -> timerMenu = MenuStack(timerPage())
            Control.Memory -> launcher.scope.launch { freeMemory() }
            Control.Previous -> launcher.services.nowPlaying.previous()
            Control.PlayPause -> launcher.services.nowPlaying.playPause()
            Control.Next -> launcher.services.nowPlaying.next()
        }
    }

    private fun leave(action: () -> Unit) {
        launcher.close(entry)
        action()
    }

    private fun timerPage() = MenuPage(
        listOf(SleepTimer.Choices.map { minutes ->
            MenuItem(if (minutes == 0) "Off" else "$minutes Minutes", checked = launcher.sleepTimer.minutes == minutes) {
                launcher.sleepTimer.set(minutes)
                timerMenu = null
            }
        }),
        title = "Sleep Timer",
    )

    internal suspend fun measureMemory() {
        memory = withContext(Dispatchers.Default) { system.memory() }
    }

    private suspend fun freeMemory() {
        if (cleaning) return
        cleaning = true
        freed = withContext(Dispatchers.Default) { system.freeMemory() }
        measureMemory()
        cleaning = false
    }
}

/** How far [x] is outside this rectangle's width; 0 within it. */
private fun Rect.horizontalGapTo(x: Float): Float = maxOf(left - x, x - right, 0f)

/** Places inside the panel, in points from its top-left corner. */
internal object ControlLayout {
    const val WIDTH = 612f
    const val PAD = 36f
    const val RADIUS = 60f
    private const val INNER = WIDTH - 2 * PAD
    private const val GAP = 20f
    private const val TOP = 156f
    private const val HALF_HEIGHT = 104f
    private const val ROUND = 114f
    private const val ROUND_TOP = TOP + 2 * HALF_HEIGHT + GAP + 26
    private const val MEMORY_TOP = ROUND_TOP + ROUND + 62
    private const val MEMORY_HEIGHT = 116f
    val media = Rect(Offset(PAD, MEMORY_TOP + MEMORY_HEIGHT + GAP), Size(INNER, 208f))
    const val HEIGHT = MEMORY_TOP + MEMORY_HEIGHT + PAD
    val heightWithMedia = media.bottom + PAD

    private fun half(column: Int, row: Int): Rect {
        val w = (INNER - GAP) / 2
        return Rect(Offset(PAD + column * (w + GAP), TOP + row * (HALF_HEIGHT + GAP)), Size(w, HALF_HEIGHT))
    }

    private fun round(column: Int) = Rect(Offset(PAD + column * (INNER - ROUND) / 3, ROUND_TOP), Size(ROUND, ROUND))
    private fun mediaButton(column: Int, size: Float) =
        Rect(Offset(media.center.x + (column - 1) * 108f - size / 2, media.bottom - 54f - size / 2), Size(size, size))

    private val places = mapOf(
        Control.Sleep to half(0, 0), Control.Network to half(1, 0), Control.Bluetooth to half(0, 1), Control.Sound to half(1, 1),
        Control.Search to round(0), Control.Screensaver to round(1), Control.Timer to round(2), Control.Settings to round(3),
        Control.Memory to Rect(Offset(PAD, MEMORY_TOP), Size(INNER, MEMORY_HEIGHT)),
        Control.Previous to mediaButton(0, 72f), Control.PlayPause to mediaButton(1, 80f), Control.Next to mediaButton(2, 72f),
    )

    fun of(control: Control): Rect = places.getValue(control)
}

private const val TOP_MARGIN = 44f

@Composable
fun ControlCenter(state: ControlCenterState) {
    val launcher = state.launcher
    val density = LocalDensity.current.density
    val playing by launcher.services.nowPlaying.nowPlaying.collectAsState()
    LaunchedEffect(state) { state.measureMemory() }

    val menu = state.timerMenu
    var lastMenu by remember { mutableStateOf<MenuStack?>(null) }
    if (menu != null) lastMenu = menu
    val x = Canvas.width - ControlLayout.WIDTH - TOP_MARGIN
    val height = menu?.page?.height ?: if (playing != null) ControlLayout.heightWithMedia else ControlLayout.HEIGHT
    val target = Rect(Offset(x, TOP_MARGIN), Size(ControlLayout.WIDTH, height))
    val pane = remember { MovingRect(target) }
    LaunchedEffect(target) { pane.animateTo(target, Motion.reflow()) }
    val depth = remember { Moving(0f) }
    LaunchedEffect(menu != null) { depth.animateTo(if (menu != null) 1f else 0f, Motion.reflow()) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .morphingPane { pane.value }
                .graphicsLayer {
                    val p = state.entry.presence.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(p, 0f, 0.3f)
                    if (!launcher.settings.reduceMotion) {
                        transformOrigin = TransformOrigin(1f, 0f)
                        val s = mix(0.86f, 1f, p)
                        scaleX = s
                        scaleY = s
                        translationX = (1f - p) * 150f * density
                    }
                }
                .glass(ControlLayout.RADIUS.dp, origin = { pane.value.topLeft * density }, tint = GlassTint.Thick, refraction = 28.dp)
        ) {
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).graphicsLayer { pushed(-depth.value, ControlLayout.WIDTH) }) {
                Box(Modifier.size(ControlLayout.WIDTH.dp, ControlLayout.heightWithMedia.dp)) {
                    Header(state)
                    Actions(state)
                    MemoryTile(state)
                    playing?.let { NowPlayingCard(state, it) }
                }
            }
            lastMenu?.let {
                MenuList(
                    it.page, it.index, it.pressed, ControlLayout.WIDTH,
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).graphicsLayer { pushed(1f - depth.value, ControlLayout.WIDTH) },
                )
            }
        }
    }
}

@Composable
private fun Header(state: ControlCenterState) {
    val now by rememberMinute()
    val launcher = state.launcher
    Column(Modifier.offset((ControlLayout.PAD + 8).dp, 30.dp)) {
        TvText(formatTime(now, launcher.settings.clock24h), TvType.Title2)
        TvText(dateText(), TvType.Caption1, color = { TvColors.SecondaryLabel })
    }
    Box(Modifier.requiredWidth(ControlLayout.WIDTH.dp).offset(y = 58.dp), contentAlignment = Alignment.TopEnd) {
        TvText(
            remember { launcher.services.system.deviceName() }, TvType.Caption1, Modifier.offset(x = -(ControlLayout.PAD + 8).dp).width(230.dp),
            color = { TvColors.SecondaryLabel }, align = TextAlign.End,
        )
    }
}

@Composable
private fun Actions(state: ControlCenterState) {
    val timer = state.launcher.sleepTimer
    val bluetooth by state.launcher.services.system.bluetooth.collectAsState()
    val sound by state.launcher.services.system.sound.collectAsState()
    val (networkGlyph, networkName) = when (state.network) {
        NetworkState.Wifi -> Glyphs.Wifi to "Wi-Fi"
        NetworkState.Ethernet -> Glyphs.Ethernet to "Ethernet"
        NetworkState.Offline -> Glyphs.WifiOff to "Wi-Fi"
    }
    WideButton(state, Control.Sleep, Glyphs.Power, "Sleep", null, TvColors.FillStrong)
    WideButton(
        state, Control.Network, networkGlyph, networkName,
        if (state.network == NetworkState.Offline) "Not Connected" else "Connected",
        if (state.network == NetworkState.Offline) TvColors.FillStrong else TvColors.Blue,
    )
    WideButton(
        state, Control.Bluetooth, Glyphs.of(bluetooth), "Bluetooth",
        bluetooth.names ?: if (bluetooth.on) "Not Connected" else "Off",
        if (bluetooth.connected) TvColors.Blue else TvColors.FillStrong,
    )
    WideButton(state, Control.Sound, Glyphs.of(sound), "Sound", if (sound.muted) "Muted" else null, TvColors.FillStrong)
    RoundButton(state, Control.Search, Glyphs.Search, "Search")
    RoundButton(state, Control.Screensaver, Glyphs.Screensaver, "Screen Saver")
    RoundButton(state, Control.Timer, Glyphs.Timer, if (timer.minutes == 0) "Sleep Timer" else "${timer.left} min", active = timer.minutes != 0)
    RoundButton(state, Control.Settings, Glyphs.Settings, "Settings")
}

/** The shared look of a control: translucent at rest, white and a little larger with focus. */
@Composable
private fun ControlSurface(
    state: ControlCenterState, control: Control, description: String, radius: Float, resting: Color = TvColors.Fill,
    grow: Float = 0.05f, content: @Composable BoxScope.(focus: () -> Float) -> Unit,
) {
    val focused = state.focus == control && state.timerMenu == null
    val pressed = state.pressed == control
    val focus = remember { Moving(if (focused) 1f else 0f) }
    val press = remember { Moving(0f) }
    LaunchedEffect(focused) { focus.animateTo(if (focused) 1f else 0f, if (focused) Motion.focusIn() else Motion.focusOut()) }
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    val shown = remember { { focus.value.coerceIn(0f, 1f) } }
    Box(
        Modifier.at(ControlLayout.of(control)).graphicsLayer {
            val s = (1f + grow * focus.value) * (1f - 0.06f * press.value)
            scaleX = s
            scaleY = s
        }.drawBehind {
            drawRoundRect(lerp(resting, TvColors.Focus, shown()), cornerRadius = CornerRadius(radius.dp.toPx()))
        }.semantics(mergeDescendants = true) {
            contentDescription = description
            selected = focused
        }
    ) { content(shown) }
}

@Composable
private fun WideButton(state: ControlCenterState, control: Control, glyph: Glyph, label: String, status: String?, badge: Color) {
    ControlSurface(state, control, label, radius = 34f) { focus ->
        Row(Modifier.fillMaxSize().offset(x = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(64.dp).drawBehind { drawCircle(if (badge == TvColors.FillStrong) lerp(badge, Color(0xFF3A3A3E), focus()) else badge) },
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(glyph, 36.dp) }
            Column(Modifier.width(150.dp)) {
                TvText(label, TvType.Caption1, color = onSurface(focus))
                if (status != null) TvText(status, StatusStyle, color = onSurface(focus, TvColors.SecondaryLabel, TvColors.OnFocusSecondary))
            }
        }
    }
}

private val StatusStyle = TvType.Caption2.copy(fontSize = 20.sp, lineHeight = 26.sp)

private fun onSurface(focus: () -> Float, resting: Color = TvColors.Label, focused: Color = TvColors.OnFocus) = ColorProducer { lerp(resting, focused, focus()) }

@Composable
private fun RoundButton(state: ControlCenterState, control: Control, glyph: Glyph, label: String, active: Boolean = false) {
    ControlSurface(state, control, label, radius = 57f, resting = if (active) TvColors.Orange else TvColors.Fill, grow = 0.08f) { focus ->
        GlyphIcon(glyph, 46.dp, Modifier.align(Alignment.Center), color = onSurface(focus))
    }
    val place = ControlLayout.of(control)
    TvText(
        label, StatusStyle, Modifier.offset((place.left - 14).dp, (place.bottom + 12).dp).width((place.width + 28).dp),
        color = { TvColors.SecondaryLabel }, align = TextAlign.Center,
    )
}

@Composable
private fun MemoryTile(state: ControlCenterState) {
    val used = remember { Moving(0f) }
    val memory = state.memory
    LaunchedEffect(memory) { if (memory != null) used.animateTo(memory.first / memory.second.toFloat(), Motion.scroll()) }
    ControlSurface(state, Control.Memory, "Free Up Memory", radius = 34f, grow = 0.03f) { focus ->
        Row(Modifier.fillMaxSize().offset(x = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Spacer(Modifier.size(76.dp).drawBehind {
                val width = 9.dp.toPx()
                val arc = Size(size.width - width, size.height - width)
                val at = Offset(width / 2, width / 2)
                val color = lerp(TvColors.Green, TvColors.Orange, ramp(used.value, 0.6f, 0.9f))
                drawArc(lerp(TvColors.FillStrong, Color(0x24000000), focus()), 0f, 360f, false, at, arc, style = Stroke(width))
                drawArc(color, -90f, 360f * used.value.coerceIn(0f, 1f), false, at, arc, style = Stroke(width, cap = StrokeCap.Round))
            })
            Column(Modifier.width(260.dp)) {
                TvText("Memory", TvType.Caption1, color = onSurface(focus))
                TvText(
                    if (memory == null) "" else "${gigabytes(memory.first)} of ${gigabytes(memory.second)} GB used",
                    StatusStyle, color = onSurface(focus, TvColors.SecondaryLabel, TvColors.OnFocusSecondary),
                )
            }
        }
        val freed = state.freed
        TvText(
            if (freed == null) "Free Up" else "$freed MB freed", TvType.Caption2, Modifier.align(Alignment.CenterEnd).offset(x = (-26).dp),
            color = if (freed == null) onSurface(focus) else onSurface(focus, TvColors.Green, Color(0xFF1B8A3A)),
        )
    }
}

private fun gigabytes(mb: Int): String = String.format(Locale.getDefault(), "%.1f", mb / 1024f)

@Composable
private fun NowPlayingCard(state: ControlCenterState, playing: NowPlaying) {
    val place = ControlLayout.media
    val picture = remember(playing.artwork) { playing.artwork?.let(::RoundedImage) }
    Box(Modifier.at(place).drawBehind { drawRoundRect(TvColors.Fill, cornerRadius = CornerRadius(34.dp.toPx())) }) {
        Spacer(Modifier.offset(20.dp, 20.dp).size(76.dp).drawBehind {
            if (picture != null) with(picture) { draw(14.dp.toPx()) } else drawRoundRect(TvColors.FillStrong, cornerRadius = CornerRadius(14.dp.toPx()))
        })
        Column(Modifier.offset(114.dp, 24.dp).width((place.width - 140).dp)) {
            TvText(playing.title, TvType.Caption1)
            TvText(playing.artist ?: state.launcher.appForPackage(playing.packageName)?.label.orEmpty(), TvType.Caption2, color = { TvColors.SecondaryLabel })
        }
    }
    MediaButton(state, Control.Previous, Glyphs.Previous, "Previous", 36f)
    MediaButton(state, Control.PlayPause, if (playing.isPlaying) Glyphs.Pause else Glyphs.Play, if (playing.isPlaying) "Pause" else "Play", 42f)
    MediaButton(state, Control.Next, Glyphs.Next, "Next", 36f)
}

@Composable
private fun MediaButton(state: ControlCenterState, control: Control, glyph: Glyph, label: String, size: Float) {
    ControlSurface(state, control, label, radius = 40f, resting = Color.Transparent, grow = 0.08f) { focus ->
        GlyphIcon(glyph, size.dp, Modifier.align(Alignment.Center), color = onSurface(focus))
    }
}
