package dev.orchard.launcher.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.lerp
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfContent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    var app by mutableStateOf<AppInfo?>(null)
        private set

    internal var page by mutableStateOf<ShelfPage?>(null)
        private set

    /** [page] as drawn: it follows once the Dock's highlight holds still. */
    internal val pages = Swap<ShelfPage>(launcher.scope, SETTLE_MS)

    /** The focused title's description while the shelf fills the screen. */
    internal val heroes = Swap<CardState>(launcher.scope, HERO_SETTLE_MS)

    internal var entered by mutableStateOf(false)
        private set

    /** Select is held down on the focused element. */
    internal var pressed by mutableStateOf(false)
        private set

    internal val focusedCard: CardState? by derivedStateOf { if (entered) page?.row?.focused else null }

    /** 0..1: the shade behind the titles; apps without any show their scene clear. */
    internal val titlesShade = Animatable(0f)

    /** px per canvas point, as laid out. */
    internal var density = 1f

    private var shelves: Map<String, ShelfContent> = emptyMap()
    private var hasAccess = true
    private var settings: LauncherSettings = launcher.services.settings.settings.value

    /** Whether the highlighted app has any titles to move up to. */
    val canEnter: Boolean get() = page != null && page?.kind != ShelfPage.Kind.Name

    init {
        scope.launch { services.shelf.shelves.collect { shelves = it; refresh() } }
        scope.launch { services.shelf.hasAccess.collect { hasAccess = it; refresh() } }
        scope.launch { services.settings.settings.collect { settings = it; refresh() } }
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
        launcher.openTitle(card.item, sharp ?: card.art, rectOf(card), ShelfMetrics.CardCorner * density * scaleOf(card), card.motion.press.value)
    }

    private fun openMenu(page: ShelfPage) {
        val card = page.row?.focused ?: return
        launcher.open(Overlay.ContextMenu(MenuTarget.Title(card.item), rectOf(card)))
    }

    private fun scaleOf(card: CardState): Float = lerp(1f, ShelfMetrics.CardScale, card.motion.focus.value)

    /** A card of the current row as it is on screen right now, in canvas px. */
    private fun rectOf(card: CardState): Rect {
        val row = page?.row ?: return Rect.Zero
        val left = ShelfMetrics.SafeX + card.x.value - row.scroll.value
        val bottom = lerp(ShelfMetrics.RestBottom, ShelfMetrics.FullBottom, launcher.home.immersion.value)
        val scale = scaleOf(card)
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
            val dx = launcher.hint.dx
            pages.show(here, dx = dx, dy = if (dx == 0f) 1f else 0f, now = entered)
            if (entered) here.prepareNeighbours()
        }
        shadeTitles(kind == ShelfPage.Kind.Titles)
        followFocus()
    }

    private fun shadeTitles(on: Boolean) {
        val target = if (on) 1f else 0f
        if (titlesShade.targetValue != target) scope.launch { titlesShade.animateTo(target, Motion.dissolve()) }
    }

    private fun wantsTitles(app: AppInfo): Boolean =
        app.id != BuiltIn.Settings && app.packageName !in settings.mutedShelves && (settings.showContinueWatching || settings.showChannels)

    private fun followFocus() {
        if (entered) heroes.show(page?.row?.focused, dx = launcher.hint.dx, dy = launcher.hint.dy)
        updateScene()
    }

    // region Artwork

    private sealed interface Scene {
        data class Title(val uri: String) : Scene
        data class App(val id: String) : Scene
        data class Wallpaper(val id: String) : Scene
    }

    private var scene: Scene? = null

    /** The focused title's own artwork, once loaded. */
    private var titleScene: SceneArt? = null
    private var sceneJob: Job? = null

    private fun updateScene() {
        val app = app
        val uri = page?.row?.focused?.item?.artUri
        val next = when {
            !settings.dynamicBackground || app == null -> Scene.Wallpaper(settings.wallpaper)
            uri != null -> Scene.Title(uri)
            else -> Scene.App(app.id)
        }
        if (next == scene) return
        scene = next
        titleScene = null
        sceneJob?.cancel()
        sceneJob = scope.launch {
            if (stage.current != null) delay(SCENE_DEBOUNCE_MS)
            val artwork = services.artwork
            if (next is Scene.Title) titleScene = artwork.scene(next.uri)
            val art = titleScene ?: if (next is Scene.Wallpaper || app == null) artwork.wallpaper(settings.wallpaper) else artwork.appScene(app)
            stage.show(art, drifts = !settings.reduceMotion)
        }
    }

    // endregion

    private companion object {
        const val SETTLE_MS = 90L

        /** Longer than the first repeats of a held button are apart. */
        const val HERO_SETTLE_MS = 135L

        /** Running along the Dock must not decode an artwork for every app passed. */
        const val SCENE_DEBOUNCE_MS = 120L
    }
}
