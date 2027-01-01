package dev.orchard.launcher.ui.shelf

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.lerp
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.data.Quiet
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.LABEL_OVERHANG
import dev.orchard.launcher.design.LabelStyle
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Top Shelf: artwork behind Home, and the highlighted Dock app's titles above the Dock.
 *
 * HomeState owns where focus is. It calls [show] whenever the highlighted Dock app changes, [enter] when focus moves up
 * out of the Dock and [exit] when it comes back. While entered it forwards every key to [onKey]; a false for Down or
 * Back means "leave the shelf". How far the shelf has taken over the screen is HomeState.immersion.
 */
@Stable
class ShelfState(private val launcher: LauncherState) : KeyTarget {
    private val services get() = launcher.services
    private val scope get() = launcher.scope

    internal val stage = SceneStage(launcher.scope)

    /** The blurred scene behind Home; the Dock's glass samples it. Never changes identity. */
    val glass: GlassSource = ShelfGlass(launcher, stage)

    /** The same scene as it is with the page at the top, and with the grid in view. */
    internal val glassAtTop: GlassSource = ShelfGlass(launcher, stage, fixed = 0f)
    internal val glassInGrid: GlassSource = ShelfGlass(launcher, stage, fixed = 1f)

    var app by mutableStateOf<AppInfo?>(null)
        private set

    internal var page by mutableStateOf<ShelfPage?>(null)
        private set

    /** [page] as drawn: it follows once the Dock's highlight holds still. */
    internal val pages = Swap<ShelfPage>(launcher.scope)

    /** The focused title's description while the shelf fills the screen. */
    internal val heroes = Swap<CardState>(launcher.scope)

    internal var entered by mutableStateOf(false)
        private set

    /** Select is held down on the focused element. */
    internal var pressed by mutableStateOf(false)
        private set

    internal val focusedCard: CardState? by derivedStateOf { if (entered) page?.row?.focused else null }

    /** 0..1: the shade behind the titles; apps without any need none behind their logo. */
    internal val titlesShade = Moving(0f)

    /** px per canvas point, as laid out. */
    internal var density = 1f

    private var shelves: Map<String, ShelfContent> = emptyMap()
    private var hasAccess = true

    /** Home has had its chance to highlight an app, so if none is, the Dock is empty. */
    private var booted = false
    private var settings: LauncherSettings = launcher.services.settings.settings.value

    /** Whether the highlighted app has any titles to move up to. */
    val canEnter: Boolean get() = page != null && page?.kind != ShelfPage.Kind.Name

    init {
        scope.launch { services.shelf.shelves.collect { shelves = it; refresh() } }
        scope.launch { services.shelf.hasAccess.collect { hasAccess = it; refresh() } }
        scope.launch { services.settings.settings.collect { settings = it; refresh() } }
        scope.launch {
            snapshotFlow { launcher.ready }.first { it }
            delay(BOOT_GRACE_MS)
            booted = true
            updateScene()
        }
    }

    fun show(app: AppInfo?) {
        val same = app?.id == this.app?.id
        this.app = app
        if (same) return
        entered = false
        pressed = false
        refresh()
    }

    fun enter() {
        if (!canEnter) return
        entered = true
        pages.show(page, now = true)
        page?.prepareNeighbours()
        heroes.show(page?.row?.focused, now = true)
        updateScene()
        warmUp()
    }

    fun exit() {
        entered = false
        pressed = false
        if (page?.rows?.isNotEmpty() == true) page?.goTo(0)
        updateScene()
    }

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        val page = page ?: return false
        if (page.kind == ShelfPage.Kind.Name) return false
        if (isMove(key, phase)) return move(page, key)
        if (key != TvKey.Select && key != TvKey.PlayPause) return false
        when (phase) {
            KeyPhase.Press -> pressed = true
            KeyPhase.Release -> pressed = false
            // Whatever opens now takes the remote, so the release may never arrive here.
            KeyPhase.Click -> { pressed = false; activate(page) }
            KeyPhase.LongPress -> { pressed = false; openMenu(page) }
            KeyPhase.Repeat -> Unit
        }
        return true
    }

    private fun move(page: ShelfPage, key: TvKey): Boolean {
        val row = page.row ?: return false
        val step = if (key == TvKey.Right || key == TvKey.Down) 1 else -1
        if (key == TvKey.Left || key == TvKey.Right) {
            if (row.index + step !in row.cards.indices) return false
            row.focus(row.index + step)
        } else {
            if (page.rowIndex + step !in page.rows.indices) return false
            page.goTo(page.rowIndex + step)
        }
        followFocus()
        return true
    }

    private fun activate(page: ShelfPage) {
        val card = page.row?.focused ?: return services.system.requestTvListingsPermission()
        // The screen-sized artwork is usually on stage already and stays sharp while the card grows.
        val sharp = titleScene?.takeIf { it.key == stage.current?.key && card.item.aspect == ShelfAspect.Wide }?.sharp
        launcher.openTitle(
            card.item, sharp ?: card.art, rectOf(card), ShelfMetrics.CardCorner * density * scaleOf(card), card.motion.press.value, rounded = sharp == null,
        )
    }

    private fun openMenu(page: ShelfPage) {
        val card = page.row?.focused ?: return
        // Where it settles: the press that opens the menu is just letting go.
        launcher.open(Overlay.ContextMenu(MenuTarget.Title(card.item), rectOf(card, ShelfMetrics.CardScale)))
    }

    /** As FocusTile draws it: grown by focus, pushed in by the click that opens it. */
    private fun scaleOf(card: CardState): Float =
        lerp(1f, ShelfMetrics.CardScale, card.motion.focus.value) * (1f - 0.07f * card.motion.press.value)

    /** A card of the current row exactly as it is on screen right now, scale included, in canvas px. */
    private fun rectOf(card: CardState, scale: Float = scaleOf(card)): Rect {
        val row = page?.row ?: return Rect.Zero
        val left = ShelfMetrics.SafeX + card.x.value - row.scroll.value
        val bottom = lerp(ShelfMetrics.RestBottom, ShelfMetrics.FullBottom, launcher.home.immersion.value)
        val growX = card.width * (scale - 1f) / 2
        val growY = row.height * (scale - 1f) / 2
        return Rect((left - growX) * density, (bottom - row.height - growY) * density, (left + card.width + growX) * density, (bottom + growY) * density)
    }

    /** Brings the page in line with the highlighted app, its titles and what we are allowed to read. */
    private fun refresh() {
        val app = app
        if (app == null) {
            page = null
            pages.show(null)
            shadeTitles(false)
            updateScene()
            return
        }
        val rows = shelves[app.packageName]?.rows.orEmpty().filter { it.items.isNotEmpty() }
        val kind = when {
            rows.isNotEmpty() -> ShelfPage.Kind.Titles
            !hasAccess && wantsTitles(app) -> ShelfPage.Kind.Prompt
            else -> ShelfPage.Kind.Name
        }
        val here = page?.takeIf { it.app.id == app.id && it.kind == kind } ?: ShelfPage(app, kind, scope)
        here.update(rows, keepFocus = entered)
        if (here !== page) {
            page = here
            // Up and down leave the direction at 0: then the titles rise into place instead.
            val dx = launcher.hint.dx * travel
            pages.show(here, dx = dx, dy = if (dx == 0f) travel else 0f, now = entered)
            if (entered) here.prepareNeighbours()
        }
        shadeTitles(kind == ShelfPage.Kind.Titles)
        followFocus()
    }

    private fun shadeTitles(on: Boolean) {
        val target = if (on) 1f else 0f
        if (titlesShade.targetValue != target) titlesShade.moveTo(target, Motion.dissolve(), scope)
    }

    /** With Reduce Motion things fade in place. */
    private val travel get() = if (settings.reduceMotion) 0f else 1f

    private fun wantsTitles(app: AppInfo): Boolean =
        app.id != BuiltIn.Settings && app.packageName !in settings.mutedShelves && (settings.showContinueWatching || settings.showChannels)

    private fun followFocus() {
        if (entered) heroes.show(page?.row?.focused, dx = launcher.hint.dx * travel, dy = launcher.hint.dy * travel)
        updateScene()
    }

    // region Artwork

    private sealed interface Scene {
        data class Title(val uri: String) : Scene
        data class Wallpaper(val id: String, val blur: Int) : Scene
    }

    private var scene: Scene? = null

    /** The focused title's own artwork, once loaded. */
    private var titleScene: SceneArt? = null
    private var sceneJob: Job? = null
    private var warmUpJob: Job? = null

    private fun updateScene() {
        if (settings.prism) return
        val app = app
        // At boot, wait for the highlighted app instead of fading in a wallpaper only to replace it.
        if (app == null && !booted) return
        // The Dock always stands on the wallpaper; a title brings up its artwork once it has the focus itself.
        val uri = if (entered && settings.dynamicBackground) page?.row?.focused?.item?.artUri else null
        val next = if (uri != null) Scene.Title(uri) else Scene.Wallpaper(settings.wallpaper, settings.blur)
        if (next == scene) return
        scene = next
        titleScene = null
        val running = sceneJob?.isActive == true || stage.layers.size > 1
        warmUpJob?.cancel()
        sceneJob?.cancel()
        sceneJob = scope.launch {
            if (stage.current != null) delay(if (running) RUN_DEBOUNCE_MS else SCENE_DEBOUNCE_MS)
            stage.show(load(next), drifts = !settings.reduceMotion)
            warmUp()
        }
    }

    private suspend fun load(next: Scene): SceneArt = coroutineScope {
        val artwork = services.artwork
        if (next is Scene.Title) {
            // Over a slow network the wallpaper stands in, rather than the artwork of the title before.
            val late = launch {
                delay(if (stage.current == null) FIRST_LATE_MS else LATE_MS)
                stage.show(artwork.softWallpaper(settings.wallpaper, settings.blur), drifts = false)
            }
            titleScene = artwork.scene(next.uri)
            late.cancel()
        }
        titleScene ?: artwork.softWallpaper(settings.wallpaper, settings.blur)
    }

    /** Once everything has come to rest, decodes what one more step to either side would show. The loader bounds it. */
    private fun warmUp() {
        warmUpJob?.cancel()
        warmUpJob = scope.launch {
            delay(WARM_UP_MS)
            if (launcher.resumed && launcher.topOverlay == null) loadNeighbours()
        }
    }

    private suspend fun loadNeighbours() {
        val row = page?.row
        if (entered && row != null) {
            if (settings.dynamicBackground) for (step in intArrayOf(1, -1)) row.cards.getOrNull(row.index + step)?.item?.artUri?.let { services.artwork.scene(it) }
            return
        }
        val dock = launcher.layout.dock
        val here = dock.indexOf(app?.id)
        if (here < 0) return
        val names = launcher.home.names
        val nameWidth = launcher.home.icons.iconWidth + LABEL_OVERHANG
        launcher.typesetter?.let { typesetter -> withContext(Quiet) { names.forEach { typesetter.line(it, LabelStyle, nameWidth) } } }
        // Then the rest of the Dock, nearest first, so that running along it finds everything ready.
        for (place in dock.indices.sortedBy { abs(it - here) }) {
            if (place == here) continue
            val beside = launcher.app(dock[place]) ?: continue
            val first = shelves[beside.packageName]?.rows?.firstOrNull { it.items.isNotEmpty() }
            if (first == null) services.artwork.logo(beside)
            else {
                launcher.typesetter?.let { typesetter -> withContext(Quiet) { typesetter.line(first.title, HeaderStyle, HEADER_WIDTH) } }
                loadCards(first.items.take(CARDS_IN_VIEW), ShelfMetrics.rowHeight(first.items))
            }
        }
        if (settings.dynamicBackground) row?.focused?.item?.artUri?.let { services.artwork.scene(it) }
    }

    private suspend fun loadCards(items: List<ShelfItem>, height: Float) {
        launcher.typesetter?.let { typesetter -> withContext(Quiet) { prepareText(typesetter, items, height) } }
        for (item in items) {
            val uri = item.artUri ?: continue
            val cut = CardCut(ShelfMetrics.cardWidth(item, height), height, density, shaded = item.progress != null)
            services.artwork.card(uri, cut.width, cut.height, cut.corner, cut.shaded)
        }
    }

    // endregion

    private companion object {
        /** Running along the Dock must not decode an artwork for every app passed. */
        const val SCENE_DEBOUNCE_MS = 120L
        const val RUN_DEBOUNCE_MS = 170L

        /** Longer than decoding a stored artwork takes on a slow box. */
        const val LATE_MS = 900L

        /** At boot the alternative is a black screen. */
        const val FIRST_LATE_MS = 200L
        const val WARM_UP_MS = 800L
        const val BOOT_GRACE_MS = 250L
        const val CARDS_IN_VIEW = 5
    }
}
