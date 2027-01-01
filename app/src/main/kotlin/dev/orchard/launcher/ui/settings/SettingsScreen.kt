package dev.orchard.launcher.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.design.LocalGlassTier
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.ui.prism.PrismSettings

private const val LIST_X = 980f
private const val LIST_WIDTH = 860f
private const val LEFT_CENTRE = 480f

@Composable
fun SettingsScreen(state: SettingsState) {
    val launcher = state.launcher
    val tier = LocalGlassTier.current
    SideEffect { state.glassInUse = tier }
    LaunchedEffect(launcher.resumed) { if (launcher.resumed) state.recheck() }
    LaunchedEffect(state) { state.followAccess() }
    LaunchedEffect(state) { state.followSmartTube() }
    LaunchedEffect(state) { state.followWeather() }
    LaunchedEffect(state) { state.followOptimizer() }

    if (state.entry.prism) return PrismSettings(state)
    OpeningWindow(state) {
        LeftPane(state)
        state.pages.forEach { page -> key(page.serial) { PageView(state, page) } }
    }
}

/**
 * The whole screen, growing out of the tile that opened it. The dark sheet and everything on it are drawn as a function
 * of the overlay's presence, so turning back half way simply runs the same picture in reverse.
 */
@Composable
private fun OpeningWindow(state: SettingsState, content: @Composable BoxScope.() -> Unit) {
    val presence = state.entry.presence
    val anchor = remember(state.entry.closing) { state.tile() }.takeUnless { state.launcher.settings.reduceMotion }
    val density = LocalDensity.current.density
    val full = remember(density) { Rect(0f, 0f, Tv.CanvasWidth * density, Tv.CanvasHeight * density) }
    val sheet = remember(density) {
        Brush.verticalGradient(0f to Color(0xFF2C2C32), 0.45f to Color(0xFF1A1A1E), 1f to Color(0xFF0D0D0F), startY = 0f, endY = full.height)
    }
    val icon = state.launcher.app(BuiltIn.Settings)?.art?.tile

    fun window(): Rect = if (anchor != null) lerp(anchor, full, presence.value) else full.deflate(full.height * 0.05f * (1f - presence.value))

    Box(Modifier.fillMaxSize().drawBehind {
        val open = presence.value.coerceIn(0f, 1f)
        val rect = window()
        // Follows the icon's own corners for as long as the icon can be seen.
        val corner = rect.height * Tv.IconCorner * 1.12f * (1f - ramp(open, 0.35f, 1f))
        drawRoundRect(sheet, rect.topLeft, rect.size, CornerRadius(corner), alpha = if (anchor != null) 1f else open)
        val tile = 1f - ramp(open, 0.05f, 0.5f)
        if (icon != null && anchor != null && tile > 0f) drawImage(
            icon,
            dstOffset = IntOffset(rect.left.toInt(), rect.top.toInt()),
            dstSize = IntSize(rect.width.toInt(), rect.height.toInt()),
            alpha = tile,
            filterQuality = FilterQuality.Low,
        )
    }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val rect = window()
                val s = rect.width / size.width
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = rect.left
                translationY = rect.center.y - size.height * s / 2
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = if (anchor != null) ramp(presence.value, 0.4f, 0.85f) else presence.value.coerceIn(0f, 1f)
            },
            content = content,
        )
    }
}

private fun ramp(value: Float, from: Float, to: Float) = ((value - from) / (to - from)).coerceIn(0f, 1f)

@Composable
private fun PageView(state: SettingsState, page: PageEntry) {
    val travel = if (state.launcher.settings.reduceMotion) 0f else 1f
    Box(Modifier.fillMaxSize().graphicsLayer {
        val shown = page.shown.value
        val covered = state.covered(page)
        translationX = ((1f - shown) * 640f - covered * 300f) * travel * density
        compositingStrategy = CompositingStrategy.ModulateAlpha
        // The old list is gone before the new one arrives in its place; two lists on top of each other are unreadable.
        alpha = ramp(shown, 0.3f, 0.85f) * (1f - ramp(covered, 0f, 0.42f))
    }) {
        TvText(page.page.title, TvType.Title2, Modifier.offset(y = 72.dp).width(Tv.CanvasWidth.dp), align = TextAlign.Center)
        SettingsList(state, page)
        if (page.id == PageId.TopRow) DockPreview(state.launcher, state.dock)
    }
}

/** Rows this far from the focused one cannot be on screen, not even while a held direction outruns the scrolling. */
private const val REACH = 14

@Composable
private fun SettingsList(state: SettingsState, page: PageEntry) {
    val layout = page.layout
    val content = page.page
    val active = page === state.top && !state.inDock
    val top = page.top
    var index = 0
    content.sections.forEachIndexed { i, section ->
        if (section.header != null) key(section.header) {
            TvText(
                section.header, TvType.Caption1, color = { TvColors.SecondaryLabel },
                modifier = Modifier.offset((LIST_X + 28f).dp, top.dp).edge(page) { layout.headerTops[i] },
            )
        }
        section.rows.forEach { row ->
            val at = index++
            if (at in page.focus - REACH..page.focus + REACH) key(row.id) {
                val focused = active && at == page.focus
                SettingsRowView(
                    row = row,
                    focused = focused,
                    pressed = focused && state.pressed,
                    width = LIST_WIDTH,
                    modifier = Modifier.zIndex(if (focused) 1f else 0f).offset(LIST_X.dp, top.dp).edge(page) { layout.rowTops[at] },
                )
            }
        }
    }
}

/** Scrolls a line of the list with the page, dissolving it as it slides under the title. */
private fun Modifier.edge(page: PageEntry, lineTop: () -> Float): Modifier = graphicsLayer {
    val y = lineTop() - page.scroll.value
    translationY = y * density
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = ramp(y, -72f, -8f)
}

/** Takes the place of the picture on the left while the name of a city is typed. */
@Composable
internal fun CityField(state: SettingsState) {
    var value by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun done(text: String) {
        keyboard?.hide()
        state.findCity(text)
    }
    BackHandler { done("") }
    // The Home button closes Settings from under it.
    DisposableEffect(Unit) { onDispose { state.findCity("") } }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        // The window has only just begun to accept a keyboard; Android learns of it with the next frame.
        repeat(3) { withFrameNanos {} }
        keyboard?.show()
    }
    Column(Modifier.offset((LEFT_CENTRE - 330f).dp, 300.dp).width(660.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TvText("Your City", TvType.Headline)
        BasicTextField(
            value = value,
            onValueChange = { value = it.take(40) },
            modifier = Modifier
                .padding(top = 34.dp)
                .fillMaxWidth()
                .drawBehind { drawRoundRect(TvColors.FillStrong, cornerRadius = CornerRadius(24.dp.toPx())) }
                .padding(horizontal = 32.dp, vertical = 20.dp)
                .focusRequester(focus)
                .onPreviewKeyEvent {
                    // The keyboard keeps directions to itself while it is up; one arriving here means it has gone.
                    val leaves = it.key == Key.DirectionDown || it.key == Key.DirectionUp || it.key == Key.DirectionCenter
                    if (leaves && it.type == KeyEventType.KeyUp) done(value)
                    leaves
                },
            singleLine = true,
            textStyle = TvType.Title3.copy(color = Color.White, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(TvColors.Blue),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { done(value) }),
        )
    }
}

/** Lines of even length, as centred text needs. */
private val Paragraph = TvType.Body.copy(lineBreak = LineBreak.Heading)

/** The picture and explanation for whatever is focused. It stays put and dissolves while pages slide past. */
@Composable
private fun LeftPane(state: SettingsState) {
    if (state.typing) return CityField(state)
    val page = state.top
    val carried = state.dock.focusedId?.takeIf { page.id == PageId.TopRow }?.let { state.launcher.app(it) }
    val row = page.focusedRow
    val art = if (carried != null) Art.App(carried.id) else row?.art ?: return
    val detail = when {
        carried == null -> row?.detail.orEmpty()
        state.dock.lifted -> "Press Left or Right to move ${carried.label}, and Select to put it down."
        else -> "Press Select to pick up ${carried.label}, then move it along the row."
    }
    val low = page.id == PageId.TopRow
    Dissolve(art to low, Modifier.fillMaxSize(), grow = 0.04f) { (art, low) ->
        ArtView(art, state.launcher, Modifier.offset((LEFT_CENTRE - 400f).dp, (if (low) 330f else 180f).dp).size(800.dp, 500.dp))
    }
    Dissolve(detail to low, Modifier.fillMaxSize(), inTurn = true) { (text, low) ->
        TvText(
            text, Paragraph, color = { TvColors.SecondaryLabel }, maxLines = 7, align = TextAlign.Center,
            modifier = Modifier.offset((LEFT_CENTRE - 330f).dp, (if (low) 776f else 712f).dp).width(660.dp),
        )
    }
}
