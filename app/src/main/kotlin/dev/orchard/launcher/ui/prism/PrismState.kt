package dev.orchard.launcher.ui.prism

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.orchard.launcher.HomeSurface
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.data.Quiet
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.toGpu
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.Accent
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.ui.home.FolderArt
import dev.orchard.launcher.ui.overlay.scaledBy
import dev.orchard.launcher.ui.overlay.times
import dev.orchard.launcher.ui.shelf.CardState
import dev.orchard.launcher.ui.shelf.SceneStage
import dev.orchard.launcher.ui.shelf.Swap
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the upper half of the screen talks about. */
internal sealed interface Hero {
    /** [item] is what the app has to go on with, or else to recommend; null if it says nothing. */
    data class App(val app: AppInfo, val item: ShelfItem?, val row: String) : Hero
    data class AllApps(val count: Int) : Hero
    data class Title(val card: CardState, val app: AppInfo?, val row: String) : Hero
}

/**
 * The Prism home screen: a top bar, a strip of apps, one feed of titles from all apps, and a sheet with every
 * app and folder. The sheet is [LauncherState.home], which also does all the rearranging.
 *
 * Nothing in here recomposes while it moves. State changes pick targets; the springs are read while drawing.
 */
@Stable
class PrismState(private val launcher: LauncherState) : HomeSurface {
    internal enum class Zone { Bar, Strip, Feed }

    private val services get() = launcher.services
    private val scope get() = launcher.scope
    private val settings: LauncherSettings get() = launcher.settings

    internal val stage = SceneStage(launcher.scope)
    val glass: GlassSource = PrismGlass(this, sheet = false)

    /** The same behind the sheet, where the background is darker. */
    internal val sheetGlass: GlassSource = PrismGlass(this, sheet = true)

    internal val strip = StripState(launcher.scope, launcher.hint)
    internal val bar = BarState(launcher, this)
    internal val rows = mutableStateListOf<FeedRow>()
    private val ghosts = mutableStateListOf<FeedRow>()
    internal val heroes = Swap<Hero>(launcher.scope)

    internal var zone by mutableStateOf(Zone.Strip)
        private set
    internal var rowIndex by mutableIntStateOf(0)
        private set
    internal var pressed by mutableStateOf(false)
        private set
    internal val row: FeedRow? get() = rows.getOrNull(rowIndex)
    internal val focusedCard: CardState? by derivedStateOf { if (zone == Zone.Feed && !sheetOpen) row?.focused else null }

    /** Points the page has moved up; 0 with the Dock in place. */
    internal val scroll = Moving(0f)

    /** 0 = home, 1 = the sheet with all apps covers it. */
    internal val sheet = Moving(0f)
    internal var sheetOpen by mutableStateOf(false)
        private set

    /** The sheet has been composed, which happens ahead of its first use. */
    internal var sheetReady by mutableStateOf(false)
        private set
    internal val heroBottom = Moving(PrismMetrics.HERO_BOTTOM)

    /** 0..1: how far the background has made room for a title and what is said about it. */
    internal val titled = Moving(0f)

    /** Px per point, as laid out. */
    internal var density = 1f
    private var started = false

    /** Rows worth composing: what is on screen, and one to come on either side. */
    internal val composed: List<FeedRow> by derivedStateOf {
        val near = if (zone == Zone.Feed) rowIndex - 1..rowIndex + 2 else 0..1
        ghosts + rows.filterIndexed { i, _ -> i in near }
    }

    init {
        scope.launch {
            snapshotFlow { launcher.ready && settings.prism }.collectLatest { on ->
                if (!on) return@collectLatest
                coroutineScope {
                    launch { snapshotFlow { stripSpecs() }.collect { strip.arrange(it); strip.hover(zone == Zone.Strip); describe() } }
                    launch { snapshotFlow { feeds }.collect(::take) }
                    launch { snapshotFlow { settings.wallpaper to settings.blur }.collect { updateScene() } }
                    launch { snapshotFlow { settings.dynamicBackground to settings.appArtwork }.collect { updateScene() } }
                    launch { snapshotFlow { settings.accent }.collect { tint() } }
                    launch { bar.follow() }
                    launch { services.shelf.hasAccess.collect { access = it } }
                    launch { begin() }
                }
            }
        }
    }

    private var access by mutableStateOf(launcher.services.shelf.hasAccess.value)
    private val feeds: List<Feed> by derivedStateOf {
        val found = FeedBuilder.build(launcher.shelves, launcher.layout, launcher.apps)
        if (access || !settings.showContinueWatching && !settings.showChannels) found else listOf(FeedBuilder.prompt()) + found
    }
    private var recents by mutableStateOf(launcher.services.recents.recents.value)

    private suspend fun begin() {
        if (!started) {
            started = true
            strip.arrival.moveTo(1f, Motion.panelIn(), scope)
        }
        // Once nothing else is going on, the sheet is made ready, so that opening it has nothing left to compose.
        scope.launch {
            delay(SHEET_AHEAD_MS)
            snapshotFlow { launcher.launchSource == null && launcher.topOverlay == null }.first { it }
            sheetReady = true
            if (!sheetOpen) launcher.home.enterSheet()
        }
        services.recents.recents.collect { recents = it }
    }

    // region Dock

    private fun stripSpecs(): List<StripSpec> {
        val apps = launcher.apps
        val pinned = launcher.layout.dock.mapNotNull(apps::get)
        val late = if (!settings.dockRecents) emptyList() else
            recents.asSequence().mapNotNull { apps[it.appId] }.filter { it !in pinned && it.id !in launcher.layout.hidden }.take(RECENTS_SHOWN).toList()
        val specs = ArrayList<StripSpec>()
        var slot = 0f
        for (app in pinned) specs += StripSpec(app.id, app.label, app.art.plate, slot++, StripSpec.Kind.Pinned)
        if (late.isNotEmpty() && pinned.isNotEmpty()) slot += StripState.GROUP_GAP
        for (app in late) specs += StripSpec(app.id, app.label, app.art.plate, slot++, StripSpec.Kind.Recent)
        if (specs.isNotEmpty()) slot += StripState.GROUP_GAP
        specs += StripSpec(ALL_APPS, "All Apps", null, slot, StripSpec.Kind.AllApps)
        return specs
    }

    // endregion

    // region Feed

    private fun take(next: List<Feed>) {
        val first = rows.isEmpty()
        val focusedKey = row?.key
        val old = rows.associateBy { it.key }
        val now = next.mapIndexed { i, feed -> old[feed.key]?.also { it.take(feed, keepFocus = zone == Zone.Feed) } ?: FeedRow(feed, i, scope, appearing = !first) }
        val gone = rows.filter { it !in now }
        rows.clear()
        rows.addAll(now)
        now.forEachIndexed { i, row -> row.moveTo(i) }
        if (gone.isNotEmpty()) scope.launch {
            ghosts += gone
            gone.map { launch { it.presence.animateTo(0f, Motion.fade()) } }.forEach { it.join() }
            ghosts -= gone.toSet()
        }
        val bottom = if (now.isEmpty()) PrismMetrics.HERO_BOTTOM_ALONE else PrismMetrics.HERO_BOTTOM
        if (!strip.arrival.isRunning && strip.arrival.value == 0f) heroBottom.snapTo(bottom)
        else if (heroBottom.targetValue != bottom) heroBottom.moveTo(bottom, Motion.scroll(), scope)
        val kept = now.indexOfFirst { it.key == focusedKey }
        rowIndex = if (kept >= 0) kept else rowIndex.coerceIn(0, now.lastIndex.coerceAtLeast(0))
        if (zone == Zone.Feed) { if (now.isEmpty()) go(Zone.Strip) else settle() } else describe()
        for (feed in next) for (item in feed.items) launcher.appForPackage(item.packageName)?.let(::prepareBadge)
    }

    /** Small copies of icons, for cards and headings. An icon drawn at a seventh of its size would flicker. */
    internal val badges = mutableStateMapOf<String, ImageBitmap>()
    private val baking = HashMap<String, ImageBitmap>()

    internal fun prepareBadge(app: AppInfo) {
        if (baking[app.packageName] === app.art.square) return
        baking[app.packageName] = app.art.square
        scope.launch { badges[app.packageName] = withContext(Quiet) { avatar(app.art.square.asAndroidBitmap()).toGpu() } }
    }

    /** An icon cut to a circle, like a channel's. */
    private fun avatar(icon: Bitmap): Bitmap {
        val small = FolderArt.shrink(icon, BADGE_PX)
        val side = BADGE_PX.toInt()
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(small, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setScale(BADGE_PX / small.width, BADGE_PX / small.height) })
        Canvas(out).drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        small.recycle()
        return out
    }

    // endregion

    // region Keys

    override val atRest: Boolean get() = !sheetOpen && zone == Zone.Strip && bar.carried == null

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (zone == Zone.Bar && bar.onKey(key, phase)) return true
        if (sheetOpen) return sheetKey(key, phase)
        if (isMove(key, phase)) return move(key, held = phase == KeyPhase.Repeat)
        when {
            key == TvKey.Select || key == TvKey.PlayPause && zone == Zone.Feed -> {
                when (phase) {
                    KeyPhase.Press -> press(true)
                    KeyPhase.Release -> press(false)
                    KeyPhase.Click -> { activate(); press(false) }
                    KeyPhase.LongPress -> { openMenu(); press(false) }
                    KeyPhase.Repeat -> Unit
                }
                return true
            }
            key == TvKey.Back && phase == KeyPhase.Click -> {
                if (zone != Zone.Strip) go(Zone.Strip) else if (strip.index != 0) { strip.focus(0); describe() }
                return true
            }
        }
        return false
    }

    /** The page with all apps: [LauncherState.home] has everything below the bar. */
    private fun sheetKey(key: TvKey, phase: KeyPhase): Boolean {
        val home = launcher.home
        if (key == TvKey.Back && phase == KeyPhase.Click && !home.editing) {
            closeSheet()
            return true
        }
        if (zone == Zone.Bar) {
            if (key == TvKey.Down && phase == KeyPhase.Press) { go(Zone.Strip); return true }
            return false
        }
        if (home.onKey(key, phase)) return true
        if (key != TvKey.Up || phase != KeyPhase.Press || home.editing) return false
        return bar.enter(home.focusedX).also { if (it) go(Zone.Bar) }
    }

    private fun press(on: Boolean) {
        pressed = on
        if (zone == Zone.Strip) strip.press(on)
    }

    private fun move(key: TvKey, held: Boolean): Boolean {
        val step = if (key == TvKey.Right || key == TvKey.Down) 1 else -1
        if (key == TvKey.Left || key == TvKey.Right) return when (zone) {
            Zone.Strip -> strip.focus(strip.index + step).also { if (it) describe() }
            Zone.Feed -> {
                val row = row ?: return false
                if (row.index + step !in row.cards.indices) return false
                row.focus(row.index + step, held)
                describe()
                true
            }
            Zone.Bar -> false
        }
        when (zone) {
            Zone.Bar -> return if (step > 0) { go(Zone.Strip); true } else false
            Zone.Strip -> when {
                step < 0 -> return bar.enter(strip.focused?.let { strip.centre(it.slot) } ?: 0f).also { if (it) go(Zone.Bar) }
                rows.isEmpty() -> return if (held) false else { openSheet(); true }
                else -> { rowIndex = 0; go(Zone.Feed) }
            }
            Zone.Feed -> when {
                rowIndex + step in rows.indices -> { rowIndex += step; settle(held) }
                step < 0 -> go(Zone.Strip)
                // A button held all the way down stops at the end of the feed.
                held -> return false
                else -> openSheet()
            }
        }
        return true
    }

    private fun go(to: Zone) {
        // The feed is at its beginning again when focus comes back to it.
        if (zone == Zone.Feed && to != Zone.Feed) rows.forEach { if (it.index != 0) it.focus(0) }
        zone = to
        settle()
    }

    /** Sends the page, the background and the text where focus now wants them. */
    private fun settle(held: Boolean = false) {
        val inFeed = zone == Zone.Feed
        strip.hover(zone == Zone.Strip)
        if (zone != Zone.Strip) strip.press(false)
        bar.focus(zone == Zone.Bar)
        launcher.home.barFocused = zone == Zone.Bar
        val to = if (inFeed) PrismMetrics.scrollFor(rowIndex) else 0f
        if (scroll.targetValue != to) scroll.moveTo(to, if (held) Motion.fastPage() else Motion.page(), scope)
        val shade = if (inFeed) 1f else 0f
        if (titled.targetValue != shade) titled.moveTo(shade, Motion.dissolve(), scope)
        describe()
    }

    private fun activate() {
        when (zone) {
            Zone.Strip -> {
                val spec = strip.focused ?: return
                if (spec.kind == StripSpec.Kind.AllApps) return openSheet()
                val app = launcher.app(spec.key) ?: return
                launcher.launch(app, rectOf(app.id) ?: return, pressed = pressOf(app.id))
            }
            Zone.Feed -> {
                val card = row?.focused ?: return
                if (row?.feed?.kind == Feed.Kind.Prompt) return services.system.requestTvListingsPermission()
                // The screen-sized artwork is usually on stage already and stays sharp while the card grows.
                val sharp = titleScene?.takeIf { it.key == stage.current?.key && card.item.aspect == ShelfAspect.Wide }?.sharp
                launcher.openTitle(
                    card.item, sharp ?: card.art, rectOf(card), PrismMetrics.CARD_CORNER * density * PrismMetrics.CARD_SCALE, card.motion.press.value,
                    rounded = sharp == null,
                )
            }
            Zone.Bar -> Unit
        }
    }

    private fun openMenu() {
        when (zone) {
            Zone.Strip -> {
                val spec = strip.focused?.takeIf { it.kind != StripSpec.Kind.AllApps } ?: return
                launcher.open(Overlay.ContextMenu(MenuTarget.App(spec.key), rectOf(spec.key) ?: return))
            }
            Zone.Feed -> {
                val card = row?.takeIf { it.feed.kind != Feed.Kind.Prompt }?.focused ?: return
                launcher.open(Overlay.ContextMenu(MenuTarget.Title(card.item), rectOf(card)))
            }
            Zone.Bar -> Unit
        }
    }

    // endregion

    // region Sheet

    fun openSheet() {
        if (sheetOpen) return
        sheetReady = true
        sheetOpen = true
        pressed = false
        launcher.home.enterSheet()
        // Coming from its tab, focus stays there, and the page is there to go down to.
        if (zone != Zone.Bar) zone = Zone.Strip
        settle()
        sheet.moveTo(1f, if (settings.reduceMotion) Motion.fade() else Motion.sheet(), scope)
    }

    /** From the tab of the page that is open already: down into it. */
    internal fun enterPage() = go(Zone.Strip)

    internal fun goHome() = if (sheetOpen) closeSheet() else enterPage()

    fun closeSheet() {
        if (!sheetOpen) return
        launcher.home.finishEditing()
        sheetOpen = false
        if (zone != Zone.Bar) zone = Zone.Strip
        settle()
        scope.launch {
            sheet.animateTo(0f, if (settings.reduceMotion) Motion.fade() else Motion.sheet())
            // Out of sight, so that it opens on the first app again without focus being seen to travel there.
            if (!sheetOpen) launcher.home.enterSheet()
        }
    }

    // endregion

    // region What overlays ask

    override fun returnToTop() {
        bar.drop()
        closeSheet()
        strip.focus(0)
        go(Zone.Strip)
    }

    override fun rectOf(key: String): Rect? {
        if (sheetOpen) return launcher.home.rectOf(key)
        if (scroll.targetValue > 0f) return null
        // Everyone expects a tile at rest and grows it by what focus adds.
        return strip.rectOf(key)?.let { it.scaledBy(1f / Tv.FocusScale) * density }
    }

    override fun pressOf(key: String): Float =
        if (sheetOpen) launcher.home.pressOf(key) else strip.tiles.firstOrNull { it.key == key }?.press?.value ?: 0f

    override fun focus(key: String) {
        if (sheetOpen) return launcher.home.focus(key)
        val at = strip.indexOf(key)
        // An app that has just left the Dock is in the sheet; the Dock's focus goes to its neighbour by itself.
        if (at >= 0) { strip.focus(at); go(Zone.Strip) }
    }

    override fun beginEditing(key: String) {
        openSheet()
        launcher.home.beginEditing(key)
    }

    override fun cardOf(itemId: String): ImageBitmap? = focusedCard?.takeIf { it.item.id == itemId }?.art

    /** A focused card of the current row as it is on screen, in canvas px. */
    private fun rectOf(card: CardState): Rect {
        val row = row ?: return Rect.Zero
        val left = PrismMetrics.EDGE + card.left - row.scroll.targetValue
        val top = PrismMetrics.FOCUS_TOP + PrismMetrics.HEADER
        return Rect(left, top, left + card.width, top + PrismMetrics.CARD_HEIGHT).scaledBy(PrismMetrics.CARD_SCALE) * density
    }

    // endregion

    // region Hero

    private val travel get() = if (settings.reduceMotion) 0f else 1f

    /** Brings the text and the artwork in line with focus. */
    private fun describe() {
        updateScene()
        if (sheetOpen) return
        val next: Hero? = when (zone) {
            Zone.Feed -> row?.let { row -> row.focused?.let { Hero.Title(it, launcher.appForPackage(it.item.packageName), row.feed.title) } }
            else -> strip.focused?.let { spec ->
                if (spec.kind == StripSpec.Kind.AllApps) Hero.AllApps(launcher.apps.size - launcher.layout.hidden.size)
                else launcher.app(spec.key)?.let { app -> featured(app).let { (item, row) -> Hero.App(app, item, row) } }
            }
        }
        // Equal content must be the same object for the swap to leave it alone.
        val shown = heroes.slots.lastOrNull { it.stay.targetValue == 1f }?.value
        heroes.show(if (next == shown) shown else next, dx = launcher.hint.dx * travel, dy = launcher.hint.dy * travel)
    }

    /** What an app has to go on with, or else the first thing it recommends, and the name of that row. */
    private fun featured(app: AppInfo): Pair<ShelfItem?, String> {
        val rows = launcher.shelves[app.packageName]?.rows.orEmpty().filter { it.items.isNotEmpty() }
        val row = rows.firstOrNull { it.kind == ShelfRowKind.ContinueWatching } ?: rows.firstOrNull() ?: return null to ""
        return row.items.first() to row.title
    }

    // endregion

    // region Background

    private sealed interface Scene {
        data class Title(val uri: String) : Scene
        data class Wallpaper(val id: String, val blur: Int) : Scene
    }

    private var scene: Scene? = null
    private var titleScene: SceneArt? = null
    private var sceneJob: Job? = null
    private var aheadJob: Job? = null

    private fun updateScene() {
        val uri = when {
            sheetOpen -> null
            zone == Zone.Feed -> if (settings.dynamicBackground) row?.focused?.item?.artUri else null
            else -> if (settings.appArtwork) strip.focused?.let { artOf(it) } else null
        }
        val next = if (uri != null) Scene.Title(uri) else Scene.Wallpaper(settings.wallpaper, settings.blur)
        if (next == scene) return
        scene = next
        titleScene = null
        val running = sceneJob?.isActive == true || stage.layers.size > 1
        aheadJob?.cancel()
        sceneJob?.cancel()
        sceneJob = scope.launch {
            // Running along a row must not decode an artwork for every title passed.
            if (stage.current != null) delay(if (running) RUN_DEBOUNCE_MS else SCENE_DEBOUNCE_MS)
            val art = load(next)
            stage.show(art, drifts = !settings.reduceMotion)
            tint()
            loadAhead()
        }
    }

    private fun artOf(spec: StripSpec): String? = launcher.app(spec.key)?.let { featured(it).first?.artUri }

    private suspend fun load(next: Scene): SceneArt = coroutineScope {
        val wallpaper = suspend { services.artwork.softWallpaper(settings.wallpaper, settings.blur) }
        if (next is Scene.Title) {
            // Over a slow network the wallpaper stands in, rather than the artwork of the title before.
            val late = launch {
                delay(LATE_MS)
                stage.show(wallpaper(), drifts = false)
            }
            titleScene = services.artwork.scene(next.uri)
            late.cancel()
        }
        titleScene ?: wallpaper()
    }

    /** Once everything has come to rest: the artwork one more step to the right would show. */
    private fun loadAhead() {
        aheadJob = scope.launch {
            delay(AHEAD_MS)
            when (zone) {
                Zone.Feed -> if (settings.dynamicBackground) row?.let { row -> row.cards.getOrNull(row.index + 1)?.item?.artUri?.let { services.artwork.scene(it) } }
                Zone.Strip -> if (settings.appArtwork && !sheetOpen) for (step in intArrayOf(1, -1)) strip.beside(step)?.let(::artOf)?.let { services.artwork.scene(it) }
                Zone.Bar -> Unit
            }
        }
    }

    private var accentFrom by mutableStateOf(Color.White)
    private var accentTo by mutableStateOf(Color.White)
    private val accentShift = Moving(1f)

    /** The colour of the light around what has focus. Read while drawing. */
    fun accentColor(): Color = lerp(accentFrom, accentTo, accentShift.value.coerceIn(0f, 1f))

    private fun tint() {
        val to = settings.accent.argb?.let { Color(it) } ?: stage.current?.accent?.lively() ?: return
        if (to == accentTo) return
        accentFrom = accentColor()
        accentTo = to
        accentShift.snapTo(0f)
        accentShift.moveTo(1f, Motion.dissolve(), scope)
    }

    /** Bright enough to be seen as light. */
    private fun Color.lively(): Color {
        val most = maxOf(red, green, blue).coerceAtLeast(0.01f)
        val full = Color(red / most, green / most, blue / most)
        return if (full.luminance() < 0.35f) lerp(full, Color.White, 0.35f) else full
    }


    /** On to the next picture; the list goes round. */
    fun nextWallpaper() {
        val all = services.artwork.wallpapers
        val next = all[(all.indexOfFirst { it.id == settings.wallpaper } + 1) % all.size]
        services.settings.update { it.copy(wallpaper = next.id) }
    }

    // endregion

    internal companion object {
        const val ALL_APPS = "prism:all"
        private const val RECENTS_SHOWN = 3
        private const val SHEET_AHEAD_MS = 1_600L
        private const val SCENE_DEBOUNCE_MS = 120L
        private const val RUN_DEBOUNCE_MS = 190L
        private const val LATE_MS = 900L
        private const val AHEAD_MS = 700L
        private const val BADGE_PX = 96f
    }
}
