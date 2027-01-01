package dev.orchard.launcher.ui.shelf

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.TileMotion
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What one Dock app shows: its rows of titles, an offer to allow reading them, or just its name. */
@Stable
internal class ShelfPage(val app: AppInfo, val kind: Kind, private val scope: CoroutineScope) {
    enum class Kind { Titles, Prompt, Name }

    var rows by mutableStateOf<List<RowState>>(emptyList())
        private set

    /** Rows whose last title went away, fading out. */
    private var ghosts by mutableStateOf<List<RowState>>(emptyList())

    var rowIndex by mutableIntStateOf(0)
        private set
    val row: RowState? get() = rows.getOrNull(rowIndex)

    /** Which row is in place, animated; row n sits at n. */
    val position = Moving(0f)

    /** The row focus came from: kept while it slides out, however far away the next one is. */
    private var previous by mutableStateOf<RowState?>(null)
    private var neighbours by mutableStateOf(false)

    /** The rows worth composing: the current one, and its neighbours once [prepareNeighbours] has run. */
    val composed: List<RowState> by derivedStateOf {
        ghosts + rows.filterIndexed { i, row -> i == rowIndex || row === previous || neighbours && i in rowIndex - 1..rowIndex + 1 }
    }

    /** Composes the rows above and below ahead of time, after the shelf has finished opening. */
    fun prepareNeighbours() {
        if (neighbours) return
        scope.launch {
            delay(NEIGHBOUR_DELAY_MS)
            neighbours = true
        }
    }

    fun goTo(index: Int) {
        if (index == rowIndex) return
        previous = row
        rowIndex = index
        scope.launch {
            position.animateTo(index.toFloat(), Motion.scroll())
            previous = null
        }
    }

    /** Takes new data in place. With [keepFocus] the focused title stays focused wherever it moved to. */
    fun update(content: List<ShelfRow>, keepFocus: Boolean) {
        val first = rows.isEmpty()
        val focusedId = row?.id
        val old = rows.associateBy { it.id }
        val next = content.distinctBy { it.id }.mapIndexed { i, data ->
            (old[data.id] ?: RowState(data.id, i, scope, appearing = !first)).also { it.update(data, keepFocus) }
        }
        val gone = rows.filter { it !in next }
        rows = next
        next.forEachIndexed { i, row -> row.moveTo(i) }
        if (gone.isNotEmpty()) {
            ghosts = ghosts + gone
            scope.launch {
                gone.map { launch { it.presence.animateTo(0f, Motion.fade()) } }.forEach { it.join() }
                ghosts = ghosts - gone.toSet()
            }
        }
        val kept = if (keepFocus) next.indexOfFirst { it.id == focusedId } else 0
        goTo(if (kept >= 0) kept else rowIndex.coerceIn(0, next.lastIndex.coerceAtLeast(0)))
    }

    private companion object {
        const val NEIGHBOUR_DELAY_MS = 420L
    }
}

/** One horizontally scrolling row. */
@Stable
internal class RowState(val id: String, index: Int, private val scope: CoroutineScope, appearing: Boolean) {
    var title by mutableStateOf("")
        private set
    var height by mutableFloatStateOf(0f)
        private set
    var cards by mutableStateOf<List<CardState>>(emptyList())
        private set

    /** Dismissed titles, shrinking away. */
    private var ghosts by mutableStateOf<List<CardState>>(emptyList())

    /** The focused (or, on returning to this row, about to be focused) card. */
    var index by mutableIntStateOf(0)
        private set
    val focused: CardState? get() = cards.getOrNull(index)

    /** How many cards from the left edge of the screen [card] is, up to the last one that fits. */
    fun placeOf(card: CardState): Float = ((card.left - scrollTarget) / (card.width + ShelfMetrics.CardGap)).coerceIn(0f, 4f)

    /** Points scrolled, animated; and where that is heading. */
    val scroll = Moving(0f)
    private var scrollTarget by mutableFloatStateOf(0f)

    /** Its place among the rows, animated while rows come and go. */
    val slot = Moving(index.toFloat())
    val presence = Moving(if (appearing) 0f else 1f)

    /** The cards worth composing: those in view or about to be, with enough slack for a held button. */
    val composed: List<CardState> by derivedStateOf {
        val from = scrollTarget - SLACK
        val to = scrollTarget + ShelfMetrics.SafeWidth + SLACK
        ghosts + cards.filter { it.right >= from && it.left <= to }
    }

    init {
        if (appearing) presence.moveTo(1f, Motion.fade(320), scope)
    }

    fun moveTo(place: Int) {
        if (slot.targetValue != place.toFloat()) slot.moveTo(place.toFloat(), Motion.scroll(), scope)
    }

    fun focus(to: Int) {
        index = to
        val card = focused ?: return
        val most = (cards.last().right - ShelfMetrics.SafeWidth).coerceAtLeast(0f)
        scrollTarget = when {
            card.left < scrollTarget -> card.left
            card.right > scrollTarget + ShelfMetrics.SafeWidth -> card.right - ShelfMetrics.SafeWidth
            else -> scrollTarget
        }.coerceAtMost(most)
        if (scroll.targetValue != scrollTarget) scroll.moveTo(scrollTarget, Motion.page(), scope)
    }

    fun update(row: ShelfRow, keepFocus: Boolean) {
        title = row.title
        height = ShelfMetrics.rowHeight(row.items)
        val first = cards.isEmpty()
        val focusedId = focused?.item?.id
        val old = cards.associateBy { it.item.id }
        var x = 0f
        val next = row.items.distinctBy { it.id }.map { item ->
            val width = ShelfMetrics.cardWidth(item, height)
            val card = old[item.id]?.also { it.update(item, x, width) } ?: CardState(item, x, width, scope, appearing = !first)
            x += width + ShelfMetrics.CardGap
            card
        }
        val gone = cards.filter { it !in next }
        cards = next
        if (gone.isNotEmpty()) {
            ghosts = ghosts + gone
            scope.launch {
                gone.map { launch { it.presence.animateTo(0f, Motion.fade()) } }.forEach { it.join() }
                ghosts = ghosts - gone.toSet()
            }
        }
        if (next.isEmpty()) return
        val kept = if (keepFocus || index > 0) next.indexOfFirst { it.item.id == focusedId } else 0
        focus(if (kept >= 0) kept else index.coerceIn(0, next.lastIndex))
    }

    private companion object {
        const val SLACK = 1000f
    }
}

@Stable
internal class CardState(item: ShelfItem, left: Float, width: Float, private val scope: CoroutineScope, appearing: Boolean) {
    var item by mutableStateOf(item)
        private set
    var width by mutableFloatStateOf(width)
        private set

    /** Where its left edge belongs in the row, in points; [x] follows. */
    var left by mutableFloatStateOf(left)
        private set
    val right: Float get() = left + width
    val x = Moving(left)
    val presence = Moving(if (appearing) 0f else 1f)
    val motion = TileMotion()

    var art by mutableStateOf<ImageBitmap?>(null)
        private set
    private var artUri: String? = null
    private var artCut: CardCut? = null

    /** The artwork cannot be had: the placeholder says the title instead. */
    var bare by mutableStateOf(item.artUri == null)
        private set

    /** 0..1: artwork that was not in memory yet fading over the placeholder. */
    val reveal = Moving(1f)

    init {
        if (appearing) presence.moveTo(1f, Motion.focusOut(), scope)
    }

    fun update(item: ShelfItem, left: Float, width: Float) {
        if (item.artUri != this.item.artUri) bare = item.artUri == null
        this.item = item
        this.left = left
        this.width = width
        if (x.targetValue != left) x.moveTo(left, Motion.reflow(), scope)
    }

    /** Takes the artwork from memory if it is there, so the card's first frame already has it. False = [load] it. */
    fun peek(artwork: ArtworkLoader, cut: CardCut): Boolean {
        val uri = item.artUri ?: return true
        if (uri == artUri && cut == artCut) return true
        art = artwork.cachedCard(uri, cut.width, cut.height, cut.corner, cut.shaded) ?: return false
        artUri = uri
        artCut = cut
        return true
    }

    /** Loads what [peek] did not find. It fades in only if the card is [settled], not still arriving itself. */
    suspend fun load(artwork: ArtworkLoader, cut: CardCut, settled: () -> Boolean) {
        val uri = item.artUri ?: return
        if (uri == artUri && cut == artCut) return
        val image = artwork.card(uri, cut.width, cut.height, cut.corner, cut.shaded)
        bare = image == null && art == null
        if (image == null) return
        val late = art == null && settled()
        if (late) reveal.snapTo(0f)
        art = image
        artUri = uri
        artCut = cut
        if (late) reveal.animateTo(1f, Motion.fade(260))
    }

    /** Off screen, the artwork is the loader's to keep or drop; a page must not hold on to all of its pictures. */
    fun release() {
        art = null
        artUri = null
    }
}
