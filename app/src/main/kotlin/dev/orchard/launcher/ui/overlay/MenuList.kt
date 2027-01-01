package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove

@Immutable
internal class MenuItem(
    val label: String,
    val glyph: Glyph? = null,
    val destructive: Boolean = false,
    val checked: Boolean = false,
    /** Selecting the item opens this page in place instead of running [action]. */
    val submenu: (() -> MenuPage)? = null,
    val action: () -> Unit = {},
)

/** One level of a menu. [title] heads a submenu, [note] explains a question. Distances are in points. */
@Immutable
internal class MenuPage(val groups: List<List<MenuItem>>, val title: String? = null, val note: String? = null) {
    val items: List<MenuItem> = groups.flatten()

    /** How many tiles stand next to each other where items are tiles. A long list gets wider, or it would not fit the screen. */
    val across: Int = if (items.size > 15) 5 else items.size.coerceIn(2, 3)
    val rowTops = FloatArray(items.size)
    val separators = ArrayList<Float>()
    val height: Float

    init {
        var y = PADDING
        if (title != null) y += TITLE
        if (note != null) y += NOTE
        var row = 0
        groups.forEachIndexed { index, group ->
            if (index > 0) {
                separators += y + GROUP_GAP / 2
                y += GROUP_GAP
            }
            repeat(group.size) {
                rowTops[row++] = y
                y += ROW
            }
        }
        height = y + PADDING
    }

    companion object {
        const val ROW = 68f
        const val PADDING = 14f
        const val GROUP_GAP = 21f
        const val TITLE = 58f
        const val NOTE = 74f
        const val RADIUS = 38f
    }
}

/** Focus and navigation through nested [MenuPage]s. */
@Stable
internal class MenuStack(root: MenuPage, private val onActivate: () -> Unit = {}) {
    val pages = mutableStateListOf(root)

    /** Items are laid out as tiles, [MenuPage.across] in a row. */
    var tiled = false

    /** The page just left, still sliding out. */
    var leaving by mutableStateOf<MenuPage?>(null)
    var index by mutableIntStateOf(root.items.indexOfFirst { it.checked }.coerceAtLeast(0))
        private set
    var pressed by mutableStateOf(false)
        private set
    private var leavingIndex = 0
    private val cameFrom = ArrayDeque<Int>()

    val page: MenuPage get() = pages.last()

    /** Which row stays highlighted on a page that is not in front: the one that opened the next page. */
    fun indexIn(page: MenuPage): Int = if (page === leaving) leavingIndex else cameFrom.getOrElse(pages.indexOf(page)) { 0 }

    fun onKey(key: TvKey, phase: KeyPhase): Boolean = when {
        isMove(key, phase) && tiled -> moveInGrid(key)
        isMove(key, phase) -> when (key) {
            TvKey.Up -> move(-1)
            TvKey.Down -> move(1)
            TvKey.Right -> page.items[index].submenu != null && activate()
            else -> pop()
        }
        key == TvKey.Select -> {
            when (phase) {
                KeyPhase.Press -> pressed = true
                KeyPhase.Click -> activate()
                KeyPhase.Release -> pressed = false
                else -> Unit
            }
            true
        }
        key == TvKey.Back && phase == KeyPhase.Click -> pop()
        else -> false
    }

    private fun moveInGrid(key: TvKey): Boolean {
        val wide = page.across
        val last = page.items.lastIndex
        index = when (key) {
            TvKey.Left -> if (index % wide > 0) index - 1 else return false
            TvKey.Right -> if (index % wide < wide - 1 && index < last) index + 1 else return false
            TvKey.Up -> if (index >= wide) index - wide else return false
            else -> if (index / wide < last / wide) minOf(index + wide, last) else return false
        }
        return true
    }

    private fun move(by: Int): Boolean {
        val next = index + by
        if (next !in page.items.indices) return false
        index = next
        return true
    }

    private fun activate(): Boolean {
        onActivate()
        val item = page.items[index]
        val submenu = item.submenu
        if (submenu == null) {
            item.action()
        } else {
            cameFrom.addLast(index)
            leaving = null
            pages += submenu()
            index = 0
        }
        return true
    }

    fun pop(): Boolean {
        if (pages.size == 1) return false
        leavingIndex = index
        leaving = pages.removeAt(pages.lastIndex)
        index = cameFrom.removeLast()
        return true
    }
}

/** The rows of [page] with one white highlight that slides between them. */
@Composable
internal fun MenuList(page: MenuPage, index: Int, pressed: Boolean, width: Float, modifier: Modifier = Modifier) {
    val highlight = remember(page) { Moving(page.rowTops[index.coerceIn(page.rowTops.indices)]) }
    val press = remember { Moving(0f) }
    LaunchedEffect(page, index) { highlight.animateTo(page.rowTops[index.coerceIn(page.rowTops.indices)], Motion.focusIn()) }
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }

    Box(modifier.size(width.dp, page.height.dp)) {
        MenuHeader(page)
        page.separators.forEach { y ->
            Spacer(
                Modifier.offset(y = (y - 1).dp).padding(horizontal = 36.dp).fillMaxWidth().height(2.dp).drawBehind { drawRect(TvColors.Hairline) }
            )
        }
        page.items.forEachIndexed { i, item ->
            MenuRow(
                item, page.rowTops[i], RowColors.Resting,
                Modifier.semantics(mergeDescendants = true) {
                    contentDescription = item.label
                    selected = i == index
                },
            )
        }
        // The same rows in dark lie on top but only show inside the highlight, so text turns exactly where its edge
        // passes. They keep their own layer: sliding re-records two clips and no text.
        Box(
            Modifier.matchParentSize().drawWithContent {
                val inset = MenuPage.PADDING.dp.toPx()
                val shrink = 0.015f * press.value
                val left = inset + size.width * shrink
                val top = highlight.value.dp.toPx() + MenuPage.ROW.dp.toPx() * shrink
                val right = size.width - left
                val bottom = highlight.value.dp.toPx() + MenuPage.ROW.dp.toPx() * (1 - shrink)
                drawRoundRect(TvColors.Focus, Offset(left, top), Size(right - left, bottom - top), CornerRadius(24.dp.toPx()))
                clipRect(left, top, right, bottom) { this@drawWithContent.drawContent() }
            }
        ) {
            Box(Modifier.matchParentSize().graphicsLayer {}.clearAndSetSemantics {}) {
                page.items.forEachIndexed { i, item -> MenuRow(item, page.rowTops[i], RowColors.Focused) }
            }
        }
    }
}

@Composable
private fun MenuHeader(page: MenuPage) {
    val title = page.title ?: return
    Row(
        Modifier.offset(y = MenuPage.PADDING.dp).padding(horizontal = 30.dp).fillMaxWidth().height(MenuPage.TITLE.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (page.note == null) {
            GlyphIcon(Glyphs.ChevronLeft, 24.dp, color = { TvColors.SecondaryLabel })
            TvText(title, TvType.Caption1, color = { TvColors.SecondaryLabel })
        } else {
            TvText(title, TvType.Body)
        }
    }
    if (page.note != null) {
        TvText(
            page.note, TvType.Caption2, maxLines = 2, color = { TvColors.SecondaryLabel },
            modifier = Modifier.offset(y = (MenuPage.PADDING + MenuPage.TITLE - 6).dp).padding(horizontal = 30.dp),
        )
    }
}

private enum class RowColors(val label: Color, val accessory: Color) {
    Resting(TvColors.Label, TvColors.TertiaryLabel),
    Focused(TvColors.OnFocus, TvColors.OnFocusSecondary),
}

@Composable
private fun MenuRow(item: MenuItem, top: Float, colors: RowColors, modifier: Modifier = Modifier) {
    val label = ColorProducer { if (item.destructive) TvColors.Red else colors.label }
    Row(
        modifier.offset(y = top.dp).padding(horizontal = (MenuPage.PADDING + 20).dp).fillMaxWidth().height(MenuPage.ROW.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.glyph != null) {
            GlyphIcon(item.glyph, 32.dp, color = label)
            Spacer(Modifier.width(20.dp))
        }
        TvText(item.label, TvType.Body, Modifier.weight(1f), color = label)
        when {
            item.submenu != null -> GlyphIcon(Glyphs.ChevronRight, 24.dp, color = { colors.accessory })
            item.checked -> GlyphIcon(Glyphs.Check, 28.dp, color = label)
        }
    }
}

/** Width a menu needs for its longest label, within sensible limits. */
internal fun menuWidth(longestLabel: Float, hasGlyphs: Boolean): Float =
    (longestLabel + (if (hasGlyphs) 52 else 0) + 2 * (MenuPage.PADDING + 20) + 44).coerceIn(420f, 640f)
