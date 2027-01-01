package dev.orchard.launcher.ui.prism

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.ui.overlay.GlyphIcon
import dev.orchard.launcher.ui.overlay.Glyphs
import dev.orchard.launcher.ui.overlay.at
import dev.orchard.launcher.ui.overlay.ramp
import dev.orchard.launcher.ui.settings.Art
import dev.orchard.launcher.ui.settings.ArtView
import dev.orchard.launcher.ui.settings.CityField
import dev.orchard.launcher.ui.settings.Dissolve
import dev.orchard.launcher.ui.settings.PageEntry
import dev.orchard.launcher.ui.settings.PageId
import dev.orchard.launcher.ui.settings.SettingsAction
import dev.orchard.launcher.ui.settings.SettingsRow
import dev.orchard.launcher.ui.settings.SettingsState
import dev.orchard.launcher.ui.settings.drawGlyph

/** The panel's place and the sizes of what is in it, in points. */
object SidePanel {
    const val WIDTH = 760f
    const val MARGIN = 28f
    const val LIST_TOP = 128f
    const val FOOTER = 148f
    const val ROW = 86f
    const val ROW_GAP = 8f
    const val VIEWPORT = Tv.CanvasHeight - 2 * MARGIN - LIST_TOP - FOOTER - 12f
    internal val place = Rect(Offset(Tv.CanvasWidth - WIDTH - MARGIN, MARGIN), Size(WIDTH, Tv.CanvasHeight - 2 * MARGIN))
}

/** Settings as a panel that slides in at the side, over a home screen that stays in view, as on Google TV. */
@Composable
internal fun PrismSettings(state: SettingsState) {
    val density = LocalDensity.current.density
    val presence = state.entry.presence
    val calm = state.launcher.settings.reduceMotion
    val place = SidePanel.place
    fun away() = if (calm) 0f else (1f - presence.value) * (SidePanel.WIDTH + 2 * SidePanel.MARGIN)

    Box(Modifier.fillMaxSize()) {
        Preview(state)
        Box(
            Modifier
                .at(place)
                .graphicsLayer {
                    translationX = away() * density
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(presence.value, 0f, 0.3f)
                }
                // Sampled where the panel comes to rest, so that sliding moves a finished picture.
                .glass(50.dp, origin = { place.topLeft * density }, tint = PanelTint, refraction = 26.dp)
        ) {
            state.pages.forEach { page -> key(page.serial) { Page(state, page) } }
            Footer(state)
        }
    }
}

/** Pictures worth seeing large (wallpapers, the remote, the other interface) float over the dimmed home screen. */
@Composable
private fun Preview(state: SettingsState) {
    Box(Modifier.fillMaxSize().graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = ramp(state.entry.presence.value, 0.5f, 1f)
    }) {
        if (state.typing) {
            Spacer(Modifier.offset(100.dp, 250.dp).size(760.dp, 280.dp).drawBehind { drawRoundRect(Color(0xF0181A22), cornerRadius = CornerRadius(50.dp.toPx())) })
            return@Box CityField(state)
        }
        val art = state.top.focusedRow?.art?.takeUnless { it is Art.Plate || it is Art.App }
        Dissolve(art, Modifier.fillMaxSize(), grow = 0.06f) { shown ->
            if (shown != null) ArtView(shown, state.launcher, Modifier.offset(140.dp, 290.dp).size(800.dp, 500.dp))
        }
    }
}

@Composable
private fun Page(state: SettingsState, page: PageEntry) {
    val travel = if (state.launcher.settings.reduceMotion) 0f else 1f
    val isRoot = page.id == PageId.Root
    Box(Modifier.fillMaxSize().graphicsLayer {
        val shown = page.shown.value
        val covered = state.covered(page)
        translationX = ((1f - shown) * SidePanel.WIDTH - covered * 260f) * travel * density
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = ramp(shown, 0.2f, 0.8f) * (1f - ramp(covered, 0f, 0.5f))
    }) {
        if (!isRoot) GlyphIcon(Glyphs.ChevronLeft, 30.dp, Modifier.offset(36.dp, 53.dp), color = { TvColors.SecondaryLabel })
        TvText(page.page.title, TitleStyle, Modifier.offset((if (isRoot) 44 else 78).dp, 40.dp).width(640.dp))
        val layout = page.layout
        val active = page === state.top
        var index = 0
        val glider = remember { Glider() }
        val scope = rememberCoroutineScope()
        val calm = state.launcher.settings.reduceMotion
        fun rect(at: Int) = Rect(Offset(MARGIN, layout.rowTops.getOrElse(at) { 0f }), Size(SidePanel.WIDTH - 2 * MARGIN, SidePanel.ROW))
        LaunchedEffect(page.focus, layout) { glider.moveTo(rect(page.focus), scope, calm) }
        val press = remember { Moving(0f) }
        val down = active && state.pressed
        LaunchedEffect(down) { press.animateTo(if (down) 1f else 0f, if (down) Motion.press() else Motion.release()) }
        Spacer(Modifier.fillMaxSize().graphicsLayer { translationY = (SidePanel.LIST_TOP - page.scroll.value) * density }.drawBehind {
            drawGlide(glider, 28f, state.launcher.prism.accentColor(), press.value)
        })
        page.page.sections.forEachIndexed { i, section ->
            if (section.header != null) key(section.header) {
                TvText(section.header, HeaderStyle, Modifier.offset(44.dp, SidePanel.LIST_TOP.dp).line(page) { layout.headerTops[i] }, color = { TvColors.SecondaryLabel })
            }
            section.rows.forEach { row ->
                val at = index++
                if (at in page.focus - REACH..page.focus + REACH) key(row.id) {
                    val focused = active && at == page.focus
                    Row(
                        state, row, focused, { glider.cover(rect(at)) },
                        Modifier.offset(MARGIN.dp, SidePanel.LIST_TOP.dp).line(page) { layout.rowTops[at] }.graphicsLayer {
                            // Rows follow their page in, one a little after the other.
                            val order = ((layout.rowTops.getOrElse(at) { 0f } - page.scroll.value) / SidePanel.ROW).coerceIn(0f, 9f)
                            val late = 0.07f * order
                            val whole = if (isRoot) state.entry.presence.value else page.shown.value
                            val here = if (calm) 1f else ((whole - late) / (1f - late)).coerceIn(0f, 1.2f)
                            translationX = (1f - here) * 120f * density
                            scaleX = 0.9f + 0.1f * here
                            scaleY = scaleX
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = here.coerceIn(0f, 1f)
                        },
                    )
                }
            }
        }
    }
}

private const val REACH = 11
private const val MARGIN = 20f

/** Scrolls with the page, and dissolves below the title and above the explanation. */
private fun Modifier.line(page: PageEntry, top: () -> Float): Modifier = graphicsLayer {
    val y = top() - page.scroll.value
    translationY = y * density
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = ramp(y, -60f, -6f) * (1f - ramp(y, SidePanel.VIEWPORT - SidePanel.ROW + 2f, SidePanel.VIEWPORT - 44f))
}

@Composable
private fun Row(state: SettingsState, row: SettingsRow, focused: Boolean, shown: () -> Float, modifier: Modifier) {
    val launcher = state.launcher
    val hop = remember { Moving(0f) }
    LaunchedEffect(focused) { if (focused) hop.animateTo(0f, Motion.jelly(), initialVelocity = 2f) }
    val main = ColorProducer { if (row.destructive) TvColors.Red else lerp(TvColors.Label, TvColors.OnFocus, shown()) }
    val quiet = ColorProducer { lerp(TvColors.SecondaryLabel, TvColors.OnFocusSecondary, shown()) }
    val isSwitch = row.action is SettingsAction.Toggle
    val on = remember { Moving(if (row.value == "On") 1f else 0f) }
    if (isSwitch) LaunchedEffect(row.value) { on.animateTo(if (row.value == "On") 1f else 0f, Motion.reflow()) }

    Box(
        modifier.size((SidePanel.WIDTH - 2 * MARGIN).dp, SidePanel.ROW.dp).clearAndSetSemantics {
            contentDescription = listOfNotNull(row.title, row.value).joinToString(", ")
            selected = focused
        }
    ) {
        val art = row.art
        val app = (art as? Art.App)?.let { launcher.app(it.id) }
        val hasPicture = art is Art.Plate || app != null
        if (hasPicture) Spacer(Modifier.offset(20.dp, (if (app != null) 21 else 16).dp).size((if (app != null) 78 else 54).dp, (if (app != null) 44 else 54).dp).graphicsLayer {
            val s = 1f + hop.value
            scaleX = s
            scaleY = s
        }.drawBehind {
            if (app != null) drawTile(app.art.plate)
            else if (art is Art.Plate) {
                drawCircle(Brush.verticalGradient(listOf(art.color.top, art.color.bottom)))
                val side = 30.dp.toPx()
                drawGlyph(art.glyph, Offset((size.width - side) / 2, (size.height - side) / 2), side, Color.White)
            }
        })
        val value = row.value?.takeUnless { isSwitch }
        Column(Modifier.align(Alignment.CenterStart).offset((if (app != null) 118 else if (hasPicture) 94 else 28).dp).width(510.dp)) {
            TvText(row.title, RowStyle, color = main)
            if (value != null) TvText(value, TvType.Caption2, color = quiet)
        }
        when {
            isSwitch -> Spacer(Modifier.align(Alignment.CenterEnd).offset((-24).dp).size(68.dp, 38.dp).drawBehind {
                val p = on.value.coerceIn(0f, 1f)
                drawRoundRect(lerp(lerp(Color(0x40FFFFFF), Color(0x38000000), shown()), Color(0xFF2F8BFF), p), cornerRadius = CornerRadius(size.height / 2))
                val r = size.height / 2 - 5.dp.toPx()
                drawCircle(Color.White, r, Offset(size.height / 2 + (size.width - size.height) * on.value, size.height / 2))
            })
            row.opensPage -> GlyphIcon(Glyphs.ChevronRight, 28.dp, Modifier.align(Alignment.CenterEnd).offset((-24).dp), color = quiet)
            row.checked == true -> GlyphIcon(Glyphs.Check, 34.dp, Modifier.align(Alignment.CenterEnd).offset((-26).dp), color = main)
        }
    }
}

/** What the focused row does, in words. */
@Composable
private fun Footer(state: SettingsState) {
    val top = SidePanel.place.height - SidePanel.FOOTER
    Spacer(Modifier.offset(44.dp, top.dp).size((SidePanel.WIDTH - 88f).dp, 2.dp).drawBehind { drawRect(TvColors.Hairline) })
    Dissolve(state.top.focusedRow?.detail.orEmpty(), Modifier.fillMaxSize(), inTurn = true) { text ->
        TvText(text, TvType.Caption2, Modifier.offset(44.dp, (top + 18f).dp).width((SidePanel.WIDTH - 88f).dp), color = { TvColors.SecondaryLabel }, maxLines = 4)
    }
}

private val TitleStyle = TvType.Headline.copy(fontWeight = FontWeight.Bold)
private val HeaderStyle = TvType.Caption2.copy(fontWeight = FontWeight.SemiBold)
private val RowStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
