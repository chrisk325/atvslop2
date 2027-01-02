package dev.orchard.launcher.ui.search

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.TileMotion
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.PLAY_STORE
import dev.orchard.launcher.model.SearchTerm
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.ui.overlay.scaledBy
import dev.orchard.launcher.ui.overlay.times
import dev.orchard.launcher.ui.prism.Feed
import dev.orchard.launcher.ui.prism.FeedRow
import dev.orchard.launcher.ui.prism.PrismMetrics
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One key of the launcher's own keyboard, which works with any remote and whatever keyboard the TV has. */
@Immutable
internal class SearchKey(val label: String, val job: Job, val rect: Rect) {
    enum class Job { Type, Delete, Space, Clear }
}

/** Where everything on the search page is, in canvas points. */
internal object SearchLayout {
    val field = Rect(Offset(PrismMetrics.EDGE, 40f), Size(PrismMetrics.VIEW, 84f))

    private const val KEY_WIDTH = 104f
    private const val KEY_HEIGHT = 66f
    private const val KEY_GAP = 10f
    private val letters = listOf("abcdefghijklm", "nopqrstuvwxyz", "1234567890.-&")
    private val jobs = listOf(SearchKey.Job.Delete, SearchKey.Job.Space, SearchKey.Job.Clear)

    /** Within [board]. */
    val keys: List<List<SearchKey>> = letters.mapIndexed { row, line ->
        val top = row * (KEY_HEIGHT + KEY_GAP)
        val wide = line.length * (KEY_WIDTH + KEY_GAP)
        line.mapIndexed { i, char -> SearchKey(char.toString(), SearchKey.Job.Type, Rect(Offset(i * (KEY_WIDTH + KEY_GAP), top), Size(KEY_WIDTH, KEY_HEIGHT))) } +
            SearchKey(jobs[row].name, jobs[row], Rect(Offset(wide, top), Size(PrismMetrics.VIEW - wide, KEY_HEIGHT)))
    }
    val board = Rect(Offset(PrismMetrics.EDGE, 148f), Size(PrismMetrics.VIEW, letters.size * (KEY_HEIGHT + KEY_GAP) - KEY_GAP))

    /** Where the first row of results begins. */
    val results = board.bottom + 34f
    const val HEADER = 56f

    /** So many icons fill a row. */
    const val TILES = 8
    const val TILE_WIDTH = 196f
    private const val TILE_GAP = (PrismMetrics.VIEW - TILES * TILE_WIDTH) / (TILES - 1)
    fun tileX(index: Int) = PrismMetrics.EDGE + index * (TILE_WIDTH + TILE_GAP)

    /** The page moves up until this much of it lies above the lower edge of the focused row. */
    const val FOLD = 1046f
}

/** An app that was found, or the offer to look in the Play Store. */
@Immutable
internal data class SearchTile(val app: AppInfo, val inStore: Boolean = false) {
    val key get() = if (inStore) "store" else app.id
    val label get() = if (inStore) "Search ${app.label.removePrefix("Google ")}" else app.label
}

/** Finds the user's own apps, titles their apps have published, and videos on YouTube, while they type. */
@Stable
class SearchState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    internal enum class Section { Apps, Titles, Videos }
    internal enum class Videos { Idle, Asking, Found, Nothing, Unreachable, NoPlayer }

    private val services get() = launcher.services

    var query by mutableStateOf("")
        private set

    /** The row of results with focus; null = the keyboard. */
    internal var section by mutableStateOf<Section?>(null)
        private set
    private var keyRow by mutableIntStateOf(0)
    private var keyColumn by mutableIntStateOf(0)
    internal val key: SearchKey get() = SearchLayout.keys[keyRow][keyColumn]
    internal var tileIndex by mutableIntStateOf(0)
        private set
    internal var pressed by mutableStateOf(false)
        private set

    internal var tiles by mutableStateOf<List<SearchTile>>(emptyList())
        private set
    internal val titles = row("titles")
    internal val videos = row("videos")
    internal var status by mutableStateOf(Videos.Idle)
        private set

    /** What plays the videos. */
    internal var player by mutableStateOf<AppInfo?>(null)
        private set

    /** Points the page has moved up. */
    internal val scroll = Moving(0f)
    internal val motions = HashMap<String, TileMotion>()

    /** Px per point; set once laid out. */
    internal var density = 1f

    internal val sections: List<Section> by derivedStateOf {
        Section.entries.filter {
            when (it) {
                Section.Apps -> tiles.isNotEmpty()
                Section.Titles -> titles.cards.isNotEmpty()
                Section.Videos -> videos.cards.isNotEmpty()
            }
        }
    }

    private fun row(name: String) = FeedRow(Feed("search:$name", "", null, emptyList(), Feed.Kind.Channel), 0, launcher.scope, appearing = false, cardsAppear = true)
    private fun FeedRow.show(items: List<ShelfItem>) = take(feed.copy(items = items), keepFocus = false)

    internal fun rowOf(section: Section): FeedRow? = when (section) {
        Section.Apps -> null
        Section.Titles -> titles
        Section.Videos -> videos
    }

    // region Finding

    private data class Library(val words: String, val apps: Map<String, AppInfo>, val hidden: Set<String>, val shelves: Map<String, ShelfContent>)

    /** Looks for what is typed for as long as the page is open. */
    internal suspend fun follow() = coroutineScope {
        launch {
            snapshotFlow { Library(query.trim(), launcher.apps, launcher.layout.hidden.toSet(), launcher.shelves) }.collectLatest { library ->
                val (apps, found) = withContext(Dispatchers.Default) { findApps(library) to findTitles(library) }
                tiles = apps
                titles.show(found)
                for (item in found) launcher.appForPackage(item.packageName)?.let(launcher.prism::prepareBadge)
                repair()
            }
        }
        launch { snapshotFlow { query }.collectLatest { findVideos(it.trim()) } }
    }

    private fun Library.visible() = apps.values.filter { it.id !in hidden }

    private fun findApps(library: Library): List<SearchTile> {
        val term = SearchTerm(library.words)
        val visible = library.visible()
        // Before anything is typed: what was used last.
        if (term.isEmpty) {
            val recent = services.recents.recents.value.mapNotNull { used -> visible.firstOrNull { it.id == used.appId } }
            return (recent + visible.sortedBy { it.label.lowercase() }).distinct().take(SearchLayout.TILES).map { SearchTile(it) }
        }
        val found = visible.map { it to term.rank(it.label) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<AppInfo, Int>> { it.second }.thenBy { it.first.label.lowercase() })
            .take(SearchLayout.TILES - 1).map { SearchTile(it.first) }
        val store = library.apps.values.firstOrNull { it.packageName == PLAY_STORE }
        return if (store == null) found else found + SearchTile(store, inStore = true)
    }

    private fun findTitles(library: Library): List<ShelfItem> {
        if (library.words.length < SHORTEST) return emptyList()
        val term = SearchTerm(library.words)
        val packages = library.visible().mapTo(HashSet()) { it.packageName }
        return library.shelves.filterKeys { it in packages }.values.flatMap { content -> content.rows.flatMap { it.items } }
            .distinctBy { it.id }
            .map { it to term.rank(it.title) }.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .distinctBy { it.first.title }
            .take(MOST_TITLES).map { it.first }
    }

    private suspend fun findVideos(words: String) {
        if (words.length < SHORTEST) {
            status = Videos.Idle
            videos.show(emptyList())
            return repair()
        }
        val app = player ?: choosePlayer()
        if (app == null) {
            status = Videos.NoPlayer
            return
        }
        player = app
        status = Videos.Asking
        // Every letter would otherwise be a question of its own.
        delay(TYPING_MS)
        val found = services.videos.find(words)
        status = if (found == null) Videos.Unreachable else if (found.isEmpty()) Videos.Nothing else Videos.Found
        videos.show(found.orEmpty().map { it.titleFor(app.packageName) })
        repair()
    }

    /** TizenTube before SmartTube before anything else that plays YouTube. */
    private suspend fun choosePlayer(): AppInfo? = services.videos.players().mapNotNull(launcher::appForPackage)
        .minWithOrNull(compareBy<AppInfo> { app -> favourites.indexOfFirst { it in app.packageName }.let { if (it < 0) favourites.size else it } }.thenBy { it.packageName })
        ?.also(launcher.prism::prepareBadge)

    /** What had focus may be gone. */
    private fun repair() {
        tileIndex = tileIndex.coerceIn(0, tiles.lastIndex.coerceAtLeast(0))
        val at = section
        if (at != null && at !in sections) section = sections.lastOrNull { it < at }
        settle()
    }

    // endregion

    // region Typing

    fun type(text: String) {
        section = null
        // Nothing is found by spaces at the beginning or in a row.
        if (text == " " && (query.isEmpty() || query.endsWith(" "))) return settle()
        query = (query + text).take(LONGEST)
        settle()
    }

    fun delete() {
        section = null
        query = query.dropLast(1)
        settle()
    }

    private fun clear() {
        query = ""
    }

    private fun strike() {
        services.system.playSound(UiSound.Select)
        when (key.job) {
            SearchKey.Job.Type -> type(key.label)
            SearchKey.Job.Space -> type(" ")
            SearchKey.Job.Delete -> delete()
            SearchKey.Job.Clear -> clear()
        }
    }

    // endregion

    // region Keys

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (isMove(key, phase)) return move(key, held = phase == KeyPhase.Repeat)
        return when (key) {
            TvKey.Select -> {
                when (phase) {
                    KeyPhase.Press -> {
                        pressed = true
                        // Letters come as the button goes down, which feels quicker than when it comes up again.
                        if (section == null) strike()
                    }
                    KeyPhase.Release -> pressed = false
                    KeyPhase.Click -> {
                        pressed = false
                        open()
                    }
                    KeyPhase.LongPress -> if (section == null && this.key.job == SearchKey.Job.Delete) clear()
                    KeyPhase.Repeat -> Unit
                }
                true
            }
            TvKey.Back -> if (phase == KeyPhase.Click && section != null) {
                section = null
                settle()
                true
            } else false
            else -> false
        }
    }

    private fun move(key: TvKey, held: Boolean): Boolean {
        val at = section
        val step = if (key == TvKey.Right || key == TvKey.Down) 1 else -1
        if (key == TvKey.Left || key == TvKey.Right) {
            if (at == null) {
                if (keyColumn + step !in SearchLayout.keys[keyRow].indices) return false
                keyColumn += step
            } else if (at == Section.Apps) {
                if (tileIndex + step !in tiles.indices) return false
                tileIndex += step
            } else {
                val row = rowOf(at) ?: return false
                if (row.index + step !in row.cards.indices) return false
                row.focus(row.index + step, held)
            }
            return true
        }
        if (at == null) {
            if (keyRow + step in SearchLayout.keys.indices) {
                keyRow += step
                return true
            }
            // Holding the button ends at the edge of the keyboard.
            if (step < 0 || held) return false
            val first = sections.firstOrNull() ?: return false
            if (first == Section.Apps) tileIndex = tiles.indices.minBy { abs(SearchLayout.tileX(it) + SearchLayout.TILE_WIDTH / 2 - PrismMetrics.EDGE - this.key.rect.center.x) }
            section = first
        } else {
            val to = sections.indexOf(at) + step
            if (to > sections.lastIndex) return false
            section = sections.getOrNull(to)
        }
        settle()
        return true
    }

    /** Opens what has focus. */
    private fun open() {
        val at = section ?: return
        if (at == Section.Apps) {
            val tile = tiles.getOrNull(tileIndex) ?: return
            val rect = placeOf(tileIndex) * density
            val press = motions[tile.key]?.press?.value ?: 0f
            val words = query.trim()
            if (tile.inStore) launcher.launch(tile.app, rect, pressed = press) { services.system.searchStore(words) }
            else launcher.launch(tile.app, rect, pressed = press)
            return
        }
        val row = rowOf(at) ?: return
        val card = row.focused ?: return
        val corner = PrismMetrics.CARD_CORNER * density * PrismMetrics.CARD_SCALE
        launcher.openTitle(card.item, card.art, placeOf(at, card.left - row.scroll.targetValue, card.width), corner, card.motion.press.value, rounded = true)
    }

    // endregion

    // region Places

    internal val tileHeight: Float get() = SearchLayout.TILE_WIDTH / launcher.shape.aspect

    private fun heightOf(section: Section): Float = SearchLayout.HEADER +
        if (section == Section.Apps) tileHeight + TILE_LABEL else PrismMetrics.CARD_HEIGHT + PrismMetrics.CAPTION_GAP + PrismMetrics.CAPTION + ROW_GAP

    /** Where [section] begins, or would begin, on a page that has not moved. */
    internal fun topOf(section: Section): Float = SearchLayout.results + sections.filter { it < section }.map(::heightOf).sum()

    /** A tile at rest, as it is on screen. */
    private fun placeOf(tile: Int) = Rect(
        Offset(SearchLayout.tileX(tile), topOf(Section.Apps) + SearchLayout.HEADER - scroll.targetValue), Size(SearchLayout.TILE_WIDTH, tileHeight),
    )

    /** A focused card as it is on screen, in px. */
    private fun placeOf(section: Section, x: Float, width: Float) = Rect(
        Offset(PrismMetrics.EDGE + x, topOf(section) + SearchLayout.HEADER - scroll.targetValue), Size(width, PrismMetrics.CARD_HEIGHT),
    ).scaledBy(PrismMetrics.CARD_SCALE) * density

    private fun settle() {
        val to = section?.let { (topOf(it) + heightOf(it) - SearchLayout.FOLD).coerceAtLeast(0f) } ?: 0f
        if (scroll.targetValue != to) scroll.moveTo(to, Motion.page(), launcher.scope)
    }

    // endregion

    private companion object {
        val favourites = listOf("tizentube", "smarttube")
        const val SHORTEST = 2
        const val LONGEST = 48
        const val MOST_TITLES = 12
        const val TYPING_MS = 450L
        const val TILE_LABEL = 92f
        const val ROW_GAP = 30f
    }
}
