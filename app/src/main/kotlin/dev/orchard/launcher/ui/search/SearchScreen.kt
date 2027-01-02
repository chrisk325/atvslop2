package dev.orchard.launcher.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.FocusTile
import dev.orchard.launcher.design.LocalTileStyle
import dev.orchard.launcher.design.LocalTypesetter
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.TileMotion
import dev.orchard.launcher.design.TileStyle
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvLine
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.ui.overlay.GlyphIcon
import dev.orchard.launcher.ui.overlay.Glyphs
import dev.orchard.launcher.ui.overlay.at
import dev.orchard.launcher.ui.overlay.ramp
import dev.orchard.launcher.ui.prism.AppBadge
import dev.orchard.launcher.ui.prism.FeedCard
import dev.orchard.launcher.ui.prism.FeedRow
import dev.orchard.launcher.ui.prism.Glider
import dev.orchard.launcher.ui.prism.PrismMetrics
import dev.orchard.launcher.ui.prism.drawGlide
import dev.orchard.launcher.ui.search.SearchState.Section
import dev.orchard.launcher.ui.shelf.CardState
import kotlinx.coroutines.flow.collectLatest

/** What is typed, the keyboard, and what was found below it. Results move up over the keyboard when focus goes down to them. */
@Composable
fun SearchScreen(state: SearchState) {
    val launcher = state.launcher
    state.density = LocalDensity.current.density
    LaunchedEffect(state) { state.follow() }
    val style = LocalTileStyle.current
    // Every result says what it is, not only the one with focus.
    val named = remember(style) { TileStyle(style.tilt, style.scale, style.ring, style.gloss, labels = true) }

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            // Steps forward while something opens, like Home does.
            val zoom = launcher.launchProgress.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = if (zoom >= 1f) 0f else 1f
            val s = 1f + 0.14f * zoom
            scaleX = s
            scaleY = s
        }
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val here = state.entry.presence.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = ramp(here, 0.1f, 0.9f)
                val rise = if (launcher.settings.reduceMotion) 0f else (1f - here) * 70f
                translationY = (rise - state.scroll.value) * density
            }
        ) {
            Field(state)
            Board(state)
            CompositionLocalProvider(LocalTileStyle provides named) { AppsFound(state) }
            CardsFound(state, Section.Titles)
            CardsFound(state, Section.Videos)
        }
    }
}

@Composable
private fun Field(state: SearchState) {
    val query = state.query
    Box(
        Modifier.at(SearchLayout.field)
            .drawBehind { drawRoundRect(TvColors.Fill, cornerRadius = CornerRadius(size.height / 2)) }
            .semantics { contentDescription = "Search, $query" }
    ) {
        GlyphIcon(Glyphs.Search, 40.dp, Modifier.align(Alignment.CenterStart).offset(30.dp), color = { TvColors.SecondaryLabel })
        Row(Modifier.align(Alignment.CenterStart).offset(92.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            // An ordinary space at the end has no width, and the cursor would stand still.
            if (query.isNotEmpty()) TvText(query.replace(' ', '\u00A0'), TvType.Headline)
            Spacer(Modifier.size(4.dp, 46.dp).drawBehind { drawRoundRect(TvColors.Blue, cornerRadius = CornerRadius(size.width / 2)) })
            if (query.isEmpty()) TvText("Apps, titles and YouTube videos", TvType.Headline, color = { TvColors.TertiaryLabel })
        }
    }
}

/** The keyboard. Its keys are painted once; only the highlight on top of them moves. */
@Composable
private fun Board(state: SearchState) {
    val launcher = state.launcher
    val typesetter = LocalTypesetter.current
    val keys = remember { SearchLayout.keys.flatten() }
    val names = remember(typesetter) { keys.map { typesetter.line(it.label, if (it.job == SearchKey.Job.Type) KeyStyle else JobStyle, it.rect.width) } }
    val glider = remember { Glider() }
    val scope = rememberCoroutineScope()
    val at = state.key
    LaunchedEffect(at) { glider.moveTo(at.rect, scope, launcher.settings.reduceMotion) }
    val here = remember { Moving(1f) }
    val focused = state.section == null
    LaunchedEffect(focused) { here.animateTo(if (focused) 1f else 0f, if (focused) Motion.focusIn() else Motion.focusOut()) }
    val press = remember { Moving(0f) }
    val down = focused && state.pressed
    LaunchedEffect(down) { press.animateTo(if (down) 1f else 0f, if (down) Motion.press() else Motion.release()) }

    Box(Modifier.at(SearchLayout.board).semantics { contentDescription = if (state.section == null) state.key.label else "Keyboard" }) {
        Spacer(Modifier.matchParentSize().graphicsLayer {}.drawBehind {
            keys.forEachIndexed { i, key ->
                val r = key.rect
                drawRoundRect(KeyFill, Offset(r.left.dp.toPx(), r.top.dp.toPx()), Size(r.width.dp.toPx(), r.height.dp.toPx()), CornerRadius(KEY_CORNER.dp.toPx()))
                drawName(names[i], r, Color.White, 1f)
            }
        })
        Spacer(Modifier.matchParentSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = here.value.coerceIn(0f, 1f)
        }.drawBehind {
            if (launcher.settings.prism) drawGlide(glider, KEY_CORNER, launcher.prism.accentColor(), press.value)
            else {
                val r = glider.rect
                val dip = press.value * 0.04f
                drawRoundRect(
                    TvColors.Focus, Offset((r.left + r.width * dip).dp.toPx(), (r.top + r.height * dip).dp.toPx()),
                    Size((r.width * (1 - 2 * dip)).dp.toPx(), (r.height * (1 - 2 * dip)).dp.toPx()), CornerRadius(KEY_CORNER.dp.toPx()),
                )
            }
            keys.forEachIndexed { i, key ->
                val cover = glider.cover(key.rect)
                if (cover > 0f) drawName(names[i], key.rect, TvColors.OnFocus, cover)
            }
        })
    }
}

private fun DrawScope.drawName(name: TextLayoutResult, key: Rect, color: Color, alpha: Float) =
    drawText(name, color, Offset(key.center.x.dp.toPx() - name.size.width / 2f, key.center.y.dp.toPx() - name.size.height / 2f), alpha = alpha)

@Composable
private fun AppsFound(state: SearchState) {
    val launcher = state.launcher
    val tiles = state.tiles
    val height = state.tileHeight
    Box(Modifier.offset(0.dp, state.topOf(Section.Apps).dp)) {
        if (tiles.isNotEmpty()) Heading(state, if (state.query.isBlank()) "Recent Apps" else if (tiles.all { it.inStore }) "No Apps Found on This TV" else "Your Apps")
        tiles.forEachIndexed { i, tile ->
            key(tile.key) {
                val to = SearchLayout.tileX(i)
                val x = remember { Moving(to) }
                LaunchedEffect(to) { x.animateTo(to, Motion.reflow()) }
                val shown = remember { Moving(0f) }
                LaunchedEffect(Unit) { shown.animateTo(1f, Motion.fade()) }
                val motion = remember { state.motions.getOrPut(tile.key) { TileMotion() } }
                Box(Modifier.graphicsLayer {
                    translationX = x.value * density
                    translationY = SearchLayout.HEADER * density
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = shown.value
                }) {
                    val face = launcher.face(tile.app)
                    val focused = { state.section == Section.Apps && state.tileIndex == i }
                    FocusTile(
                        focused = focused, width = SearchLayout.TILE_WIDTH.dp, height = height.dp, corner = (height * launcher.shape.corner).dp,
                        label = tile.label, pressed = { focused() && state.pressed }, motion = motion,
                    ) { drawTile(face) }
                }
            }
        }
    }
}

@Composable
private fun CardsFound(state: SearchState, section: Section) {
    val row = state.rowOf(section) ?: return
    val top = state.topOf(section)
    val y = remember { Moving(top) }
    LaunchedEffect(top) { y.animateTo(top, Motion.reflow()) }
    val shown = remember { Moving(0f) }
    val video = section == Section.Videos
    val note = if (video) state.status.note() else null
    val there = row.cards.isNotEmpty() || note != null
    LaunchedEffect(there) { shown.animateTo(if (there) 1f else 0f, Motion.fade()) }

    Box(Modifier.graphicsLayer {
        translationY = y.value * density
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = shown.value
    }) {
        if (there) if (video) Heading(state, "YouTube", state.player, state.player?.let { "Plays in ${it.label}" }) else Heading(state, "From Your Apps")
        if (row.cards.isEmpty() && note != null) TvText(note, TvType.Body, Modifier.offset(PrismMetrics.EDGE.dp, (SearchLayout.HEADER + 10f).dp), color = { TvColors.SecondaryLabel })
        Box(Modifier.graphicsLayer {
            translationX = (PrismMetrics.EDGE - row.scroll.value) * density
            translationY = SearchLayout.HEADER * density
        }) { Cards(state, section, row) }
    }
}

/** One more card per frame, so no single frame pays for everything that was found. */
@Composable
private fun Cards(state: SearchState, section: Section, row: FeedRow) {
    val admitted = remember(row) { mutableStateListOf<CardState>() }
    LaunchedEffect(row) {
        snapshotFlow { row.composed }.collectLatest { near ->
            admitted.retainAll(near)
            for (card in near) if (card !in admitted) {
                admitted += card
                withFrameNanos {}
            }
        }
    }
    admitted.forEach { card ->
        key(card) {
            val focused = { state.section == section && row.focused === card }
            FeedCard(state.launcher, card, focused, pressed = { focused() && state.pressed })
        }
    }
}

@Composable
private fun Heading(state: SearchState, title: String, app: AppInfo? = null, more: String? = null) {
    Row(
        Modifier.offset(PrismMetrics.EDGE.dp).size(1400.dp, 40.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app != null) AppBadge(state.launcher, app, 36f)
        TvLine(title, HeadingStyle, 760f)
        if (more != null) TvText(more, TvType.Caption1, color = { TvColors.SecondaryLabel })
    }
}

private fun SearchState.Videos.note(): String? = when (this) {
    SearchState.Videos.Idle, SearchState.Videos.Found -> null
    SearchState.Videos.Asking -> "Searching…"
    SearchState.Videos.Nothing -> "No videos found."
    SearchState.Videos.Unreachable -> "YouTube did not answer. Change the search to try again."
    SearchState.Videos.NoPlayer -> "Install TizenTube or another YouTube app to see videos here."
}

private const val KEY_CORNER = 20f
private val KeyFill = Color(0x1FFFFFFF)
private val KeyStyle = TvType.Callout
private val JobStyle = TvType.Caption1.copy(fontWeight = FontWeight.SemiBold)
private val HeadingStyle = TvType.Callout.copy(fontWeight = FontWeight.Bold)
