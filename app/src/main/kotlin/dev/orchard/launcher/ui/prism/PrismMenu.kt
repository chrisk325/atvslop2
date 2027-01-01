package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.MovingRect
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.focusRing
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.model.folder
import dev.orchard.launcher.ui.overlay.ContextMenuState
import dev.orchard.launcher.ui.overlay.Glyph
import dev.orchard.launcher.ui.overlay.GlyphIcon
import dev.orchard.launcher.ui.overlay.Glyphs
import dev.orchard.launcher.ui.overlay.MenuItem
import dev.orchard.launcher.ui.overlay.MenuPage
import dev.orchard.launcher.ui.overlay.morphingPane
import dev.orchard.launcher.ui.overlay.pushed
import dev.orchard.launcher.ui.overlay.ramp
import dev.orchard.launcher.ui.overlay.times

/** Where things are in a menu made of tiles, in points. */
internal object MenuGrid {
    private const val LEAST = 3
    const val CELL_W = 184f
    const val CELL_H = 126f
    const val GAP = 16f
    const val PAD = 28f
    const val HEADER = 84f
    const val NOTE = 38f
    const val RADIUS = 52f

    private fun top(page: MenuPage) = PAD + HEADER + if (page.note != null) NOTE else 0f
    fun cell(page: MenuPage, index: Int) = page.across.let { columns ->
        Rect(Offset(PAD + index % columns * (CELL_W + GAP), top(page) + index / columns * (CELL_H + GAP)), Size(CELL_W, CELL_H))
    }

    fun size(page: MenuPage): Size {
        val rows = (page.items.size + page.across - 1) / page.across
        // Headings need the room of three tiles.
        return Size(2 * PAD + maxOf(LEAST, page.across) * (CELL_W + GAP) - GAP, top(page) + rows * (CELL_H + GAP) - GAP + PAD)
    }
}

/** A held app, title or button opens a panel of actions beside it, made like the Control Panel. It pops open with a bounce. */
@Composable
internal fun PrismMenu(state: ContextMenuState) {
    val density = LocalDensity.current.density
    val launcher = state.launcher
    val stack = state.stack
    SideEffect { state.density = density; stack.tiled = true }
    val calm = launcher.settings.reduceMotion
    val held = remember { state.overlay.anchor * (1f / density) }
    val presence = state.entry.presence

    fun paneFor(page: MenuPage): Rect {
        val size = MenuGrid.size(page)
        val side = when {
            held.right + GAP + size.width <= Tv.CanvasWidth - EDGE -> held.right + GAP
            held.left - GAP - size.width >= EDGE -> held.left - GAP - size.width
            else -> (held.center.x - size.width / 2f).coerceIn(EDGE, Tv.CanvasWidth - EDGE - size.width)
        }
        // What is at the top of the screen has its menu below it, everything else beside it.
        val hangs = held.center.y < 260f
        val x = if (hangs) (held.center.x - size.width / 2f).coerceIn(EDGE, Tv.CanvasWidth - EDGE - size.width) else side
        val y = if (hangs) held.bottom + 46f else held.center.y - size.height / 2f
        return Rect(Offset(x, y.coerceAtMost(Tv.CanvasHeight - EDGE - size.height).coerceAtLeast(EDGE)), size)
    }

    val pane = remember { MovingRect(paneFor(stack.page)) }
    val depth = remember { Moving(stack.pages.lastIndex.toFloat()) }
    LaunchedEffect(stack.page) { pane.animateTo(paneFor(stack.page), Motion.reflow()) }
    LaunchedEffect(stack.pages.size) {
        depth.animateTo(stack.pages.lastIndex.toFloat(), Motion.reflow())
        stack.leaving = null
    }
    // The height trails the width, so the pane pops open like a drop of water.
    val lag = remember { Moving(0f) }
    LaunchedEffect(state.entry.closing) { lag.animateTo(if (state.entry.closing) 0f else 1f, if (state.entry.closing || calm) Motion.panelOut() else Motion.jelly()) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .morphingPane { pane.value }
                .graphicsLayer {
                    val p = presence.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(p, 0f, 0.35f)
                    if (!calm) {
                        scaleX = 0.3f + 0.7f * p
                        scaleY = 0.2f + 0.8f * lag.value
                    }
                    val r = pane.value
                    transformOrigin = TransformOrigin(((held.center.x - r.left) / r.width).coerceIn(0f, 1f), ((held.center.y - r.top) / r.height).coerceIn(0f, 1f))
                }
                .glass(MenuGrid.RADIUS.dp, origin = { pane.value.topLeft * density }, tint = PanelTint, refraction = 24.dp)
        ) {
            (stack.pages + listOfNotNull(stack.leaving)).forEachIndexed { level, page ->
                key(page) {
                    val size = MenuGrid.size(page)
                    Box(Modifier.requiredSize(size.width.dp, size.height.dp).align(Alignment.TopStart).graphicsLayer { pushed(level - depth.value, size.width) }) {
                        Heading(state, page)
                        page.items.forEachIndexed { i, item ->
                            val current = page === stack.page
                            ActionTile(state, item, MenuGrid.cell(page, i), i, focused = i == if (current) stack.index else stack.indexIn(page), pressed = current && stack.pressed, cascades = level == 0 && !calm)
                        }
                    }
                }
            }
        }
    }
}

/** What the menu is about: its picture and name, or the question being asked. */
@Composable
private fun Heading(state: ContextMenuState, page: MenuPage) {
    val launcher = state.launcher
    val width = MenuGrid.size(page).width - 2 * MenuGrid.PAD
    Row(
        Modifier.offset(MenuGrid.PAD.dp, 20.dp).size(width.dp, 64.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        val target = state.overlay.target
        val app = when (target) {
            is MenuTarget.App -> launcher.app(target.id)
            is MenuTarget.Title -> launcher.appForPackage(target.item.packageName)
            else -> null
        }
        if (page.title == null && app != null) {
            LaunchedEffect(app) { launcher.prism.prepareBadge(app) }
            AppBadge(launcher, app, 56f)
        }
        val name = page.title ?: when (target) {
            is MenuTarget.App -> app?.label.orEmpty()
            is MenuTarget.Folder -> remember { launcher.layout.folder(target.folderId)?.name }.orEmpty()
            is MenuTarget.Title -> target.item.title
            is MenuTarget.Bar -> target.item.title
        }
        TvText(name, HeadingStyle, Modifier.width((width - 80f).dp))
    }
    if (page.note != null) TvText(
        page.note, TvType.Caption2, Modifier.offset(MenuGrid.PAD.dp, 84.dp).width(width.dp), color = { TvColors.SecondaryLabel },
    )
}

@Composable
private fun ActionTile(state: ContextMenuState, item: MenuItem, place: Rect, index: Int, focused: Boolean, pressed: Boolean, cascades: Boolean) {
    val focus = remember { Moving(if (focused) 1f else 0f) }
    val press = remember { Moving(0f) }
    LaunchedEffect(focused) { focus.animateTo(if (focused) 1f else 0f, if (focused) Motion.pop() else Motion.focusOut()) }
    LaunchedEffect(pressed && focused) { press.animateTo(if (pressed && focused) 1f else 0f, if (pressed && focused) Motion.press() else Motion.release()) }
    val shown = remember { { focus.value.coerceIn(0f, 1f) } }
    Box(
        Modifier.offset(place.left.dp, place.top.dp).size(place.width.dp, place.height.dp).graphicsLayer {
            val late = if (cascades) 0.1f + 0.06f * index else 0f
            val here = if (cascades) ((state.entry.presence.value - late) / (1f - late)).coerceAtLeast(0f) else 1f
            val s = (1f + 0.05f * focus.value) * (1f - 0.08f * press.value) * (0.6f + 0.4f * here)
            scaleX = s
            scaleY = s
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = here.coerceIn(0f, 1f)
        }.semantics(mergeDescendants = true) {
            contentDescription = item.label
            selected = focused
        }
    ) {
        Spacer(Modifier.matchParentSize().drawBehind { drawRoundRect(lerp(Color(0x1AFFFFFF), TvColors.Focus, shown()), cornerRadius = CornerRadius(30.dp.toPx())) })
        Spacer(Modifier.matchParentSize().focusRing(30.dp, state.launcher.prism::accentColor, shown))
        val glyph = item.glyph ?: if (item.checked) Glyphs.Check else Glyphs.Add
        Box(
            Modifier.offset(16.dp, 14.dp).size(54.dp).drawBehind { drawCircle(if (item.checked) TvColors.Blue else if (item.destructive) TvColors.Red else colorOf(glyph) ?: lerp(Color(0x29FFFFFF), Color(0xFF3A3A42), shown())) },
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(glyph, 30.dp) }
        if (item.submenu != null) GlyphIcon(
            Glyphs.ChevronRight, 24.dp, Modifier.align(Alignment.TopEnd).offset((-16).dp, 29.dp), color = ColorProducer { lerp(TvColors.SecondaryLabel, TvColors.OnFocusSecondary, shown()) },
        )
        TvText(
            item.label, LabelStyle, Modifier.align(Alignment.BottomStart).offset(18.dp, (-13).dp).width((place.width - 30f).dp),
            color = ColorProducer { lerp(TvColors.Label, TvColors.OnFocus, shown()) },
        )
    }
}

/** The actions people look for have a colour of their own. */
private fun colorOf(glyph: Glyph): Color? = when (glyph) {
    Glyphs.Open, Glyphs.Play -> TvColors.Blue
    Glyphs.Grid, Glyphs.Move -> TvColors.Indigo
    Glyphs.MoveTo, Glyphs.NewFolder, Glyphs.Folder -> TvColors.Teal
    Glyphs.Hide, Glyphs.Remove -> TvColors.Orange
    Glyphs.Add -> TvColors.Green
    else -> null
}

private val HeadingStyle = TvType.Callout.copy(fontWeight = FontWeight.Bold)
private val LabelStyle = TvType.Caption2.copy(fontWeight = FontWeight.SemiBold)
private const val GAP = 44f
private const val EDGE = 44f
