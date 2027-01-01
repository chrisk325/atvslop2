package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.R
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawRim
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.ui.prism.PanelTint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The App Switcher: recent apps as a deck of large cards, the newest in front. */
@Stable
class SwitcherState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    val cards = mutableStateListOf<AppInfo>().apply { addAll(launcher.services.recents.recents.value.mapNotNull { launcher.app(it.appId) }) }

    /** Cards on their way up and out. */
    internal val thrown = mutableStateListOf<AppInfo>()
    var index by mutableIntStateOf(0)
        private set
    var closeAllFocused by mutableStateOf(false)
        private set
    var pressed by mutableStateOf(false)
        private set

    /** How far the front card is pressed in. */
    internal val press = Moving(0f)

    /** Px per point; set once laid out. */
    internal var density = 1f

    /** The pictures on the cards, by app id. */
    internal val posters = HashMap<String, ImageBitmap>()

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (isMove(key, phase)) return when (key) {
            TvKey.Left, TvKey.Right -> {
                val next = index + if (key == TvKey.Left) -1 else 1
                if (closeAllFocused || next !in cards.indices) return false
                index = next
                true
            }
            TvKey.Up -> when {
                closeAllFocused -> { closeAllFocused = false; true }
                // A held button would throw the whole deck away.
                phase == KeyPhase.Press && cards.isNotEmpty() -> { closeApp(); true }
                else -> false
            }
            else -> if (!closeAllFocused && cards.isNotEmpty()) { closeAllFocused = true; true } else false
        }
        if (key != TvKey.Select) return false
        when (phase) {
            KeyPhase.Press -> pressed = true
            KeyPhase.Release -> pressed = false
            KeyPhase.Click -> {
                pressed = false
                if (closeAllFocused) closeAll() else open()
            }
            else -> Unit
        }
        return true
    }

    private fun open() {
        val app = cards.getOrNull(index) ?: return
        launcher.launch(
            app, deck().front * density, posters[app.id] ?: app.art.tile, deck().radius * density,
            pressed = press.value * (1f - SwitcherDeck.PRESSED) / PRESS_DEPTH,
        )
        // The deck stays where it is and sinks into the dark; it leaves once the app covers it, or not at all if Back takes the app back.
        launcher.scope.launch {
            snapshotFlow { launcher.launchSource == null || launcher.launchProgress.value > 0.98f }.first { it }
            if (launcher.launchSource != null) launcher.close(entry)
        }
    }

    private fun closeApp() {
        val app = cards.removeAt(index)
        thrown += app
        index = index.coerceAtMost((cards.size - 1).coerceAtLeast(0))
        launcher.services.recents.close(app.id)
    }

    private fun closeAll() {
        thrown += cards
        cards.clear()
        index = 0
        closeAllFocused = false
        launcher.services.recents.closeAll()
        launcher.scope.launch {
            delay(CLOSE_ALL_MS)
            launcher.close(entry)
        }
    }

    private companion object {
        /** Long enough to watch the cards leave. */
        const val CLOSE_ALL_MS = 420L
    }
}

/** Where a card sits, by how many places it is from the front. In points. */
internal interface Deck {
    val front: Rect

    /** Places away from the front at which a card is out of sight. */
    val reach: Float
    fun offsetX(distance: Float): Float
    fun scale(distance: Float): Float

    /** Corners of the front card. */
    val radius: Float get() = SwitcherDeck.RADIUS

    /** Top of the button that closes all. */
    val buttonTop: Float get() = 936f

    /** Cards come up from below instead of in from the side. */
    val rises: Boolean get() = false

    /** How much darker a card is than the front one. */
    fun shade(distance: Float): Float = 0.42f * ramp(abs(distance), 0f, 1f)
}

internal fun SwitcherState.deck(): Deck = if (entry.prism) TrayDeck else SwitcherDeck

internal object SwitcherDeck : Deck {
    const val WIDTH = 1100f
    const val HEIGHT = 619f
    const val RADIUS = 40f
    const val PRESSED = 0.965f
    private const val CENTER_Y = 566f
    override val front = Rect(Offset((Canvas.width - WIDTH) / 2, CENTER_Y - HEIGHT / 2), Size(WIDTH, HEIGHT))
    override val reach = 2.6f

    /**
     * Moves quickly out to the side and then barely further. Half a place away two cards stand edge to edge, which is
     * when they trade places in depth, so neither is ever seen jumping in front of the other.
     */
    override fun offsetX(distance: Float): Float {
        val d = abs(distance)
        return sign(distance) * (470f * (1 - exp(-7f * d)) + 10f * d + 52f * d * d)
    }

    override fun scale(distance: Float): Float = 0.735f.pow(abs(distance))
}

/** Prism's: a film strip of cards on a tray that comes up from the bottom of the screen. */
internal object TrayDeck : Deck {
    private const val WIDTH = 590f
    private const val HEIGHT = WIDTH * SwitcherDeck.HEIGHT / SwitcherDeck.WIDTH
    private const val CENTER_Y = 752f
    private const val SMALL = 0.8f
    private const val GAP = 40f
    val tray = Rect(Offset(28f, 436f), Size(Canvas.width - 56f, Canvas.height - 436f - 28f))
    override val front = Rect(Offset((Canvas.width - WIDTH) / 2, CENTER_Y - HEIGHT / 2), Size(WIDTH, HEIGHT))
    override val reach = 2.1f
    override val radius = 24f
    override val buttonTop = 952f
    override val rises = true

    /** Neighbours keep the same distance from edge to edge while they grow and shrink. */
    override fun offsetX(distance: Float): Float {
        val d = abs(distance)
        val first = WIDTH * (1f + SMALL) / 2f + GAP
        return sign(distance) * (first * d.coerceAtMost(1f) + (WIDTH * SMALL + GAP) * (d - 1f).coerceAtLeast(0f))
    }

    override fun scale(distance: Float): Float = 1f - (1f - SMALL) * abs(distance).coerceAtMost(1f)
    override fun shade(distance: Float): Float = 0.30f * ramp(abs(distance), 0f, 1f)
}

@Composable
fun Switcher(state: SwitcherState) {
    val launcher = state.launcher
    state.density = LocalDensity.current.density
    val context = LocalContext.current
    val baker = remember { PosterBaker(launcher.services.artwork, context.resources.getFont(R.font.inter_variable)) }

    /** The place in the deck that is in front, in motion. */
    val position = remember { Moving(state.index.toFloat()) }
    LaunchedEffect(state.index) { position.animateTo(state.index.toFloat(), Motion.reflow()) }
    val pressed = state.pressed && !state.closeAllFocused
    LaunchedEffect(pressed) { state.press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    val inFront by remember { derivedStateOf { position.value.roundToInt() } }

    Box(Modifier.fillMaxSize()) {
        if (state.entry.prism) Tray(state)
        (state.cards + state.thrown).forEachIndexed { i, app ->
            key(app.id) {
                val thrown = i >= state.cards.size
                SwitcherCard(state, baker, app, slot = i, thrown = thrown, depth = -abs(i - inFront).toFloat()) { position.value }
            }
        }
        EmptyDeck(state)
        CloseAllButton(state)
    }
}

@Composable
private fun Tray(state: SwitcherState) {
    val density = LocalDensity.current.density
    Box(
        Modifier.zIndex(-100f).at(TrayDeck.tray).graphicsLayer {
            translationY = (1f - state.entry.presence.value) * 680f * density
        }.glass(50.dp, origin = { TrayDeck.tray.topLeft * density }, tint = PanelTint, refraction = 26.dp)
    ) { TvText("Recent Apps", TvType.Caption1, Modifier.offset(44.dp, 30.dp), color = { TvColors.SecondaryLabel }) }
}

@Composable
private fun SwitcherCard(state: SwitcherState, baker: PosterBaker, app: AppInfo, slot: Int, thrown: Boolean, depth: Float, position: () -> Float) {
    val launcher = state.launcher
    val deck = state.deck()
    val place = remember { Moving(slot.toFloat()) }
    val throwing = remember { Moving(0f) }
    val focused = !thrown && slot == state.index && !state.closeAllFocused
    val attention = remember { Moving(1f) }
    LaunchedEffect(slot, thrown) { if (!thrown) place.animateTo(slot.toFloat(), Motion.reflow()) }
    LaunchedEffect(thrown) {
        if (thrown) {
            delay((abs(place.value - position()) * 45).toLong())
            throwing.animateTo(1f, Motion.scroll())
            state.thrown -= app
        }
    }
    LaunchedEffect(state.closeAllFocused) { attention.animateTo(if (state.closeAllFocused) 0f else 1f, Motion.focusIn()) }

    // Only the cards around the front can be seen; the rest of the deck costs no memory.
    val near = abs(slot - state.index) <= 2
    var poster by remember { mutableStateOf<ImageBitmap?>(null) }
    val developed = remember { Moving(0f) }
    LaunchedEffect(near) {
        if (near && poster == null) {
            val baked = baker.bake(app, launcher.shelves[app.packageName])
            state.posters[app.id] = baked
            poster = baked
            developed.animateTo(1f, Motion.fade(180))
        }
    }
    val picture = remember(poster) { poster?.let(::RoundedImage) }
    val blank = remember { Brush.linearGradient(listOf(app.art.accent, app.art.accentDeep)) }

    fun distance() = place.value - position()

    // Thrown cards leave in front of the ones closing the gap, in the order they lay in.
    val layer = remember(thrown) { 1f - abs(place.value - position()) / 100f }

    /** Newer cards arrive first, each a little behind the one in front of it. */
    fun arrival(): Float {
        val p = state.entry.presence.value
        val late = 0.14f * abs(slot - state.index).coerceAtMost(3)
        return if (launcher.settings.reduceMotion) 1f else (p - late * (1f - p.coerceIn(0f, 1f)))
    }

    Box(
        Modifier.zIndex(if (thrown) layer else depth).at(deck.front).graphicsLayer {
            val d = distance()
            val away = throwing.value
            val near01 = 1f - ramp(abs(d), 0f, 1f)
            val s = deck.scale(d) * (if (focused) mix(1f, SwitcherDeck.PRESSED, state.press.value) else 1f) * mix(1f, mix(0.965f, 1f, attention.value), near01) * (1f - 0.1f * away)
            scaleX = s
            scaleY = s
            translationX = (deck.offsetX(d) + if (deck.rises) 0f else (1f - arrival()) * 1700f) * density
            translationY = (-away * 980f + if (deck.rises) (1f - arrival()) * 700f else 0f) * density
            compositingStrategy = CompositingStrategy.ModulateAlpha
            // The zoom takes over the front card's picture as soon as its app opens.
            alpha = if (abs(d) > deck.reach || launcher.launchSource?.key == app.id) 0f
            else ramp(state.entry.presence.value, 0f, 0.4f) * (1f - ramp(away, 0.45f, 1f)) * (1f - ramp(abs(d), deck.reach - 0.6f, deck.reach))
        }
    ) {
        Spacer(
            Modifier.matchParentSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = 0.55f
                translationY = 22f * density
            }.drawBehind { drawTileShadow(deck.radius * density) }
        )
        Spacer(
            Modifier.matchParentSize().semantics {
                contentDescription = app.label
                selected = focused
            }.drawBehind {
                val radius = CornerRadius(deck.radius * density)
                if (developed.value < 1f) {
                    drawRoundRect(blank, cornerRadius = radius)
                }
                if (picture != null) with(picture) { draw(radius.x, developed.value) }
                drawRim(radius.x, alpha = 0.7f)
            }
        )
        // Cards further back are darker. In a layer of its own, so turning the deck re-records nothing.
        Spacer(
            Modifier.matchParentSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = deck.shade(distance()) + 0.12f * (1f - attention.value.coerceIn(0f, 1f))
            }.drawBehind { drawRoundRect(Color.Black, cornerRadius = CornerRadius(deck.radius * density)) }
        )
    }

    // The app's icon and name ride above the card and overtake it a little, which sets them apart in depth.
    Row(
        Modifier.zIndex(2f).offset(y = (deck.front.top - 96).dp).fillMaxWidth().graphicsLayer {
            val d = distance()
            translationX = (deck.offsetX(d) * 1.25f + if (deck.rises) 0f else (1f - arrival()) * 2100f) * density
            translationY = (-throwing.value * 980f + if (deck.rises) (1f - arrival()) * 620f else 0f) * density
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = (1f - ramp(abs(d), 0.05f, 0.55f)) * (1f - ramp(throwing.value, 0f, 0.5f)) * ramp(state.entry.presence.value, 0.2f, 0.9f)
        },
        horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size((60f * launcher.shape.aspect).dp, 60.dp).drawBehind { drawTile(launcher.face(app)) })
        TvText(app.label, TvType.Headline)
    }
}

@Composable
private fun CloseAllButton(state: SwitcherState) {
    val focus = remember { Moving(0f) }
    val shown = remember { Moving(if (state.cards.isEmpty()) 0f else 1f) }
    val press = remember { Moving(0f) }
    LaunchedEffect(state.closeAllFocused) { focus.animateTo(if (state.closeAllFocused) 1f else 0f, if (state.closeAllFocused) Motion.focusIn() else Motion.focusOut()) }
    LaunchedEffect(state.cards.isEmpty()) { shown.animateTo(if (state.cards.isEmpty()) 0f else 1f, Motion.focusOut()) }
    val pressed = state.closeAllFocused && state.pressed
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    Box(Modifier.fillMaxWidth().offset(y = state.deck().buttonTop.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .graphicsLayer {
                    val s = (1f + 0.08f * focus.value) * (1f - 0.06f * press.value)
                    scaleX = s
                    scaleY = s
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(state.entry.presence.value, 0.4f, 1f) * shown.value.coerceIn(0f, 1f)
                    translationY = (1f - state.entry.presence.value) * 60f * density
                }
                .drawBehind { drawRoundRect(lerp(TvColors.Fill, TvColors.Focus, focus.value.coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height / 2)) }
                .semantics { selected = state.closeAllFocused }
                .padding(horizontal = 44.dp, vertical = 15.dp)
        ) {
            TvText("Close All", TvType.Body, color = { lerp(TvColors.Label, TvColors.OnFocus, focus.value.coerceIn(0f, 1f)) })
        }
    }
}

@Composable
private fun EmptyDeck(state: SwitcherState) {
    val shown = remember { Moving(if (state.cards.isEmpty()) 1f else 0f) }
    LaunchedEffect(state.cards.isEmpty()) { shown.animateTo(if (state.cards.isEmpty()) 1f else 0f, Motion.focusOut()) }
    if (state.cards.isNotEmpty()) return
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = shown.value.coerceIn(0f, 1f) * ramp(state.entry.presence.value, 0.3f, 1f)
        },
        contentAlignment = Alignment.Center,
    ) { TvText("No Recent Apps", TvType.Title3, color = { TvColors.SecondaryLabel }) }
}
