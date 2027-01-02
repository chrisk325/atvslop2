package dev.orchard.launcher.ui.prism

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.ui.shelf.CardState
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One row of Prism's feed, as plain data. [app] is null for a row that mixes titles of several apps. */
@Immutable
internal data class Feed(val key: String, val title: String, val app: AppInfo?, val items: List<ShelfItem>, val kind: Kind) {
    enum class Kind { Resume, Channel, Prompt }
}

/** Puts what all apps publish into one feed: everything to go on with first, then each app's own rows. */
internal object FeedBuilder {
    const val RESUME = "resume"
    const val PROMPT = "prism:prompt"
    private const val MOST_RESUMABLE = 24
    private const val MOST_ROWS = 16

    fun build(shelves: Map<String, ShelfContent>, layout: HomeLayout, apps: Map<String, AppInfo>): List<Feed> {
        val order = order(layout, apps)
        val contents = order.mapNotNull { app -> shelves[app.packageName]?.let { app to it } }
        val resumable = contents.flatMap { (_, content) -> content.rows.filter { it.kind == ShelfRowKind.ContinueWatching }.flatMap { it.items } }
            .distinctBy { it.id }
            // Stable, so titles whose apps do not say when they were watched stay in the order of the Dock.
            .sortedByDescending { it.watchedAt }
            .take(MOST_RESUMABLE)
        val feeds = ArrayList<Feed>()
        if (resumable.isNotEmpty()) feeds += Feed(RESUME, "Continue Watching", null, resumable, Feed.Kind.Resume)
        // Players that borrow another one's rows (TizenTube has SmartTube's) bring the same ones; the first in the Dock has them.
        val seen = HashSet<String>()
        for ((app, content) in contents) for (row in content.rows) {
            if (row.kind != ShelfRowKind.Channel || row.items.isEmpty()) continue
            val videos = row.items.joinToString("|") { it.id }
            if (!seen.add(videos)) continue
            feeds += Feed("${app.packageName}/${row.id}", row.title, app, row.items, Feed.Kind.Channel)
        }
        return feeds.take(MOST_ROWS)
    }

    fun prompt() = Feed(
        PROMPT, "Continue Watching", null,
        listOf(ShelfItem(PROMPT, "", "Show What You’re Watching", "Press Select to allow access")), Feed.Kind.Prompt,
    )

    /** One app per package, the Dock's first. Hidden apps stay out of the feed as well. */
    private fun order(layout: HomeLayout, apps: Map<String, AppInfo>): List<AppInfo> {
        val ids = layout.dock + layout.grid.flatMap { if (it is GridNode.Folder) it.apps else listOf(it.key) }
        return ids.mapNotNull(apps::get).filter { it.id != BuiltIn.Settings }.distinctBy { it.packageName }
    }
}

/** A row on screen. */
@Stable
internal class FeedRow(
    feed: Feed, place: Int, private val scope: CoroutineScope, appearing: Boolean,
    /** How much of it can be seen at once, and how wide a card is; in points. */
    private val view: Float = PrismMetrics.VIEW,
    /** Even the first cards fade in. */
    private val cardsAppear: Boolean = false,
    private val widthOf: (ShelfItem) -> Float = { floor(PrismMetrics.CARD_HEIGHT * it.aspect.ratio) },
) {
    val key = feed.key
    var feed by mutableStateOf(feed)
        private set
    var cards by mutableStateOf<List<CardState>>(emptyList())
        private set
    private var ghosts by mutableStateOf<List<CardState>>(emptyList())
    var index by mutableIntStateOf(0)
        private set
    val focused: CardState? get() = cards.getOrNull(index)

    val scroll = Moving(0f)
    private var scrollTarget by mutableFloatStateOf(0f)

    /** Its place among the rows, animated while rows come and go. */
    val slot = Moving(place.toFloat())
    val presence = Moving(if (appearing) 0f else 1f)

    val composed: List<CardState> by derivedStateOf {
        val from = scrollTarget - SLACK
        val to = scrollTarget + view + SLACK
        ghosts + cards.filter { it.right >= from && it.left <= to }
    }

    init {
        if (appearing) presence.moveTo(1f, Motion.fade(320), scope)
        take(feed, keepFocus = false)
    }

    fun moveTo(place: Int) {
        if (slot.targetValue != place.toFloat()) slot.moveTo(place.toFloat(), Motion.scroll(), scope)
    }

    fun focus(to: Int, held: Boolean = false) {
        index = to.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
        val card = focused ?: return
        // The focused card stands at the left and the row slides along below it, until its end is in view.
        val most = (cards.last().right - view).coerceAtLeast(0f)
        scrollTarget = card.left.coerceAtMost(most)
        if (scroll.targetValue != scrollTarget) scroll.moveTo(scrollTarget, if (held) Motion.fastPage() else Motion.page(), scope)
    }

    fun take(next: Feed, keepFocus: Boolean) {
        val first = cards.isEmpty()
        feed = next
        val focusedId = focused?.item?.id
        val old = cards.associateBy { it.item.id }
        var x = 0f
        val now = next.items.distinctBy { it.id }.map { item ->
            val width = widthOf(item)
            val card = old[item.id]?.also { it.update(item, x, width) } ?: CardState(item, x, width, scope, appearing = cardsAppear || !first)
            x += width + PrismMetrics.CARD_GAP
            card
        }
        val gone = cards.filter { it !in now }
        cards = now
        if (gone.isNotEmpty()) {
            ghosts = ghosts + gone
            scope.launch {
                gone.map { launch { it.presence.animateTo(0f, Motion.fade()) } }.forEach { it.join() }
                ghosts = ghosts - gone.toSet()
            }
        }
        if (now.isEmpty()) return
        val kept = if (keepFocus) now.indexOfFirst { it.item.id == focusedId } else 0
        focus(if (kept >= 0) kept else index.coerceIn(0, now.lastIndex))
    }

    private companion object {
        const val SLACK = 900f
    }
}
