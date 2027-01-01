package dev.orchard.launcher.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.GlassTint
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.MovingRect
import dev.orchard.launcher.design.TileBaker
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.drawRim
import dev.orchard.launcher.design.drawTile
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.BarItem
import dev.orchard.launcher.model.BarSide
import dev.orchard.launcher.model.BarStyle
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfRowKind
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.model.addToFolder
import dev.orchard.launcher.model.folder
import dev.orchard.launcher.model.folderOf
import dev.orchard.launcher.model.hide
import dev.orchard.launcher.model.isInDock
import dev.orchard.launcher.model.moveOutOfFolder
import dev.orchard.launcher.model.place
import dev.orchard.launcher.model.placeInDock
import dev.orchard.launcher.model.placeInGrid
import dev.orchard.launcher.model.sideOf
import dev.orchard.launcher.model.wrapInFolder
import dev.orchard.launcher.ui.settings.PageId
import dev.orchard.launcher.ui.shelf.ShelfMetrics
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The menu that springs out of a held icon, folder or title. */
@Stable
class ContextMenuState(val launcher: LauncherState, val entry: OverlayEntry, val overlay: Overlay.ContextMenu) : KeyTarget {
    /** The held tile will not be where it was when the menu closes, so it fades instead of settling back. */
    internal var uprooted by mutableStateOf(false)
        private set
    internal var titleArt: ImageBitmap? = (overlay.target as? MenuTarget.Title)?.takeIf { entry.prism }?.let { launcher.surface.cardOf(it.item.id) }
    internal var titleRounded = titleArt != null

    /** Px per point; set once laid out. */
    internal var density = 1f

    internal val stack = MenuStack(rootPage()) { launcher.services.system.playSound(UiSound.Select) }

    private val services get() = launcher.services

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean = stack.onKey(key, phase)

    private fun close() = launcher.close(entry)

    /** Prism's tiles have room for two short words. */
    private fun named(long: String, short: String) = if (entry.prism) short else long

    private fun item(label: String, glyph: Glyph?, destructive: Boolean = false, action: () -> Unit) =
        MenuItem(label, glyph, destructive) { close(); action() }

    private fun page(vararg groups: List<MenuItem?>, title: String? = null, note: String? = null) =
        MenuPage(groups.map { it.filterNotNull() }.filter { it.isNotEmpty() }, title, note)

    private fun rootPage(): MenuPage = when (val target = overlay.target) {
        is MenuTarget.App -> launcher.app(target.id)?.let { appPage(it, target.folderId) }
        is MenuTarget.Folder -> launcher.layout.folder(target.folderId)?.let(::folderPage)
        is MenuTarget.Title -> titlePage(target.item)
        is MenuTarget.Bar -> barPage(target.item)
    } ?: page(listOf(MenuItem("Cancel", Glyphs.Close, action = ::close)))

    // region Apps

    private fun appPage(app: AppInfo, folderId: String?): MenuPage {
        val moveTo = MenuItem("Move to", Glyphs.MoveTo, submenu = { movePage(app, folderId) })
        val edit = item(named("Edit Home Screen", "Rearrange"), Glyphs.Grid) { edit(app.id, folderId) }
        if (app.id == BuiltIn.Settings) return page(listOf(edit, moveTo))
        val recent = services.recents.recents.value.any { it.appId == app.id }
        return page(
            listOf(item("Open", Glyphs.Open) { launcher.launch(app, overlay.anchor) }),
            listOf(edit, moveTo, item("Hide App", Glyphs.Hide) { uprooted = true; relocate(null) { it.hide(app.id) } }),
            listOf(
                item("App Info", Glyphs.Info) { services.system.appDetails(app.packageName) },
                if (recent) item("Close App", Glyphs.Close) { services.recents.close(app.id) } else null,
            ),
            listOf(if (app.removable) MenuItem("Delete App", Glyphs.Trash, destructive = true, submenu = { confirmPage(app) }) else null),
        )
    }

    private fun confirmPage(app: AppInfo) = page(
        listOf(item("Delete", Glyphs.Trash, destructive = true) { services.system.uninstall(app.packageName) }, MenuItem("Cancel", Glyphs.Close, action = ::close)),
        title = "Delete “${app.label}”?",
        note = "Deleting this app will also delete its data.",
    )

    private fun movePage(app: AppInfo, folderId: String?): MenuPage {
        val layout = launcher.layout
        val home = when {
            folderId != null -> move("Home Screen", Glyphs.Home, app.id) { it.moveOutOfFolder(app.id) }
            layout.isInDock(app.id) -> move("Home Screen", Glyphs.Home, app.id) { it.placeInGrid(app.id, 0) }
            // At the very end a full Dock would hand the new app straight back to the grid.
            else -> move("Top Row", Glyphs.TopRow, app.id) { it.placeInDock(app.id, minOf(it.dock.size, launcher.dockCapacity - 1), launcher.dockCapacity) }
        }
        val newId = UUID.randomUUID().toString()
        val current = layout.folderOf(app.id)
        val folders = layout.grid.filterIsInstance<GridNode.Folder>().filter { it != current }
        return page(
            listOf(home, move("New Folder", Glyphs.NewFolder, "folder:$newId") { it.wrapInFolder(newId, "New Folder", app.id) }),
            folders.map { folder -> move(folder.name, Glyphs.Folder, folder.key) { it.addToFolder(folder.folderId, app.id) } },
            title = "Move to",
        )
    }

    private fun move(label: String, glyph: Glyph, focusKey: String, transform: (HomeLayout) -> HomeLayout) =
        item(label, glyph) { uprooted = true; relocate(focusKey, transform) }

    /** Edits the layout; focus on Home follows to [focusKey] once Home knows about the change. */
    private fun relocate(focusKey: String?, transform: (HomeLayout) -> HomeLayout) {
        services.layout.update(transform)
        val folderId = (overlay.target as? MenuTarget.App)?.folderId
        launcher.scope.launch {
            snapshotFlow { launcher.layout }.first { it == services.layout.layout.value }
            // Inside a folder that is still there, focus stays in it.
            if (focusKey != null && (folderId == null || launcher.layout.folder(folderId) == null)) launcher.surface.focus(focusKey)
        }
    }

    private fun edit(key: String, folderId: String?) {
        val folder = launcher.overlays.firstOrNull { !it.closing && (it.state as? FolderState)?.overlay?.folderId == folderId }?.state as? FolderState
        if (folderId != null && folder != null) folder.beginEditing(key) else launcher.surface.beginEditing(key)
    }

    // endregion

    private fun folderPage(folder: GridNode.Folder): MenuPage {
        val overlay = Overlay.Folder(folder.folderId, overlay.anchor)
        return page(
            listOf(
                item("Open", Glyphs.Folder) { afterClosing { launcher.open(overlay) } },
                item("Rename", Glyphs.Rename) { afterClosing { (launcher.open(overlay).state as FolderState).beginRenaming() } },
            ),
            listOf(item(named("Edit Home Screen", "Rearrange"), Glyphs.Grid) { launcher.surface.beginEditing(folder.key) }),
            listOf(item("Delete Folder", Glyphs.Trash, destructive = true) {
                uprooted = true
                relocate(folder.apps.first()) { layout ->
                    // Each app lands right behind the folder, so the last one goes first.
                    layout.folder(folder.folderId)?.apps.orEmpty().asReversed().fold(layout) { l, id -> l.moveOutOfFolder(id) }
                }
            }),
        )
    }

    /** What opens next photographs the screen for its backdrop, and this menu must not be in the picture. */
    private fun afterClosing(action: () -> Unit) {
        launcher.scope.launch {
            snapshotFlow { entry in launcher.overlays }.first { !it }
            action()
        }
    }

    private fun titlePage(item: ShelfItem): MenuPage {
        val app = launcher.appForPackage(item.packageName)
        val resumable = launcher.shelves[item.packageName]?.rows.orEmpty()
            .any { row -> row.kind == ShelfRowKind.ContinueWatching && row.items.any { it.id == item.id } }
        return page(
            listOf(
                item(if (item.progress != null) "Resume" else "Play", Glyphs.Play) {
                    launcher.openTitle(item, titleArt, overlay.anchor, TITLE_CORNER * density, rounded = titleRounded)
                },
                app?.let { item(named("Open ${it.label}", "Open App"), Glyphs.Open) { launcher.launch(it, launcher.surface.rectOf(it.id) ?: iconRect(overlay.anchor)) } },
            ),
            listOf(
                if (resumable) item(named("Remove from Continue Watching", "Remove"), Glyphs.Remove) { uprooted = true; services.shelf.dismiss(item) } else null,
                app?.takeIf { launcher.settings.prism }?.let {
                    item("Hide Its Titles", Glyphs.Hide) {
                        uprooted = true
                        services.settings.update { s -> s.copy(mutedShelves = s.mutedShelves + it.packageName) }
                    }
                },
            ),
        )
    }

    /** Everything about one thing on Prism's top bar, and the bar itself. */
    private fun barPage(held: BarItem): MenuPage {
        fun change(to: (LauncherSettings) -> LauncherSettings) = services.settings.update(to)
        return page(
            listOf(
                item("Move", Glyphs.Move) { launcher.prism.bar.pickUp(held) },
                item("Remove", Glyphs.Remove) { change { it.copy(topBar = it.topBar.place(held, null)) } },
            ),
            listOf(
                MenuItem("Add to Bar", Glyphs.Add, submenu = {
                    val side = launcher.settings.topBar.sideOf(held) ?: BarSide.Right
                    val others = BarItem.entries.filter { launcher.settings.topBar.sideOf(it) == null }
                    page(
                        others.map { new -> item(new.title, null) { change { it.copy(topBar = it.topBar.place(new, side)) } } }
                            .ifEmpty { listOf(MenuItem("Everything Is There", action = ::close)) },
                        title = "Add to Bar",
                    )
                }),
                MenuItem("Background", Glyphs.Style, submenu = {
                    page(
                        BarStyle.entries.map { style -> MenuItem(style.title, checked = launcher.settings.barStyle == style) { close(); change { it.copy(barStyle = style) } } },
                        title = "Background",
                    )
                }),
                item("Bar Settings", Glyphs.Settings) { afterClosing { launcher.open(Overlay.Settings(anchor = null, page = PageId.TopBar)) } },
            ),
        )
    }

    /** An icon-shaped rectangle in the middle of a title's card. */
    private fun iconRect(card: Rect): Rect {
        val h = card.height * 0.8f
        val w = h * launcher.shape.aspect
        return Rect(Offset(card.center.x - w / 2, card.center.y - h / 2), Size(w, h))
    }

    internal companion object {
        /** Corner radius of a focused Top Shelf card, in points. */
        const val TITLE_CORNER = ShelfMetrics.CardCorner * ShelfMetrics.CardScale
    }
}

private const val GAP = 30f

/** How much a held tile grows beyond its focused size. */
internal const val HELD_SCALE = 1.045f

@Composable
fun ContextMenu(state: ContextMenuState) {
    val density = LocalDensity.current.density
    state.density = density
    val anchor = remember { (state.overlay.anchor * (1f / density)).let { if (state.overlay.target is MenuTarget.Title) it else it.focused() } }
    val held = remember { anchor.scaledBy(HELD_SCALE) }
    val measurer = rememberTextMeasurer()
    val width = remember {
        val page = state.stack.pages.first()
        menuWidth(page.items.maxOf { measurer.measure(it.label, TvType.Body, maxLines = 1).size.width } / density, hasGlyphs = true)
    }
    val x = when {
        held.right + GAP + width <= Canvas.right - Tv.SafeX.value / 2 -> held.right + GAP
        held.left - GAP - width >= Tv.SafeX.value / 2 -> held.left - GAP - width
        else -> Canvas.right - Tv.SafeX.value - width
    }
    fun paneFor(page: MenuPage): Rect {
        val top = held.top.coerceAtMost(Canvas.bottom - Tv.SafeY.value - page.height).coerceAtLeast(Tv.SafeY.value)
        return Rect(Offset(x, top), Size(width, page.height))
    }

    val pane = remember { MovingRect(paneFor(state.stack.page)) }
    val depth = remember { Moving(state.stack.pages.lastIndex.toFloat()) }
    LaunchedEffect(state.stack.page) { pane.animateTo(paneFor(state.stack.page), Motion.reflow()) }
    LaunchedEffect(state.stack.pages.size) {
        depth.animateTo(state.stack.pages.lastIndex.toFloat(), Motion.reflow())
        state.stack.leaving = null
    }

    Box(Modifier.fillMaxSize()) {
        HeldTile(state, anchor)
        Box(
            Modifier
                .morphingPane { pane.value }
                .graphicsLayer {
                    val p = state.entry.presence.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(p, 0f, 0.45f)
                    val s = if (state.launcher.settings.reduceMotion) 1f else mix(0.7f, 1f, p)
                    scaleX = s
                    scaleY = s
                    val r = pane.value
                    transformOrigin = TransformOrigin(if (x > held.center.x) 0f else 1f, ((held.center.y - r.top) / r.height).coerceIn(0f, 1f))
                }
                .glass(MenuPage.RADIUS.dp, origin = { pane.value.topLeft * density }, tint = GlassTint.Thick)
        ) {
            val stack = state.stack
            (stack.pages + listOfNotNull(stack.leaving)).forEachIndexed { level, page ->
                key(page) {
                    val current = page === stack.page
                    MenuList(
                        page = page,
                        index = if (current) stack.index else stack.indexIn(page),
                        pressed = current && stack.pressed,
                        width = width,
                        modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).graphicsLayer { pushed(level - depth.value, width) },
                    )
                }
            }
        }
    }
}

/** A page of a pushed stack: [offset] is how many levels it is ahead of (+) or behind (-) the one being shown. */
internal fun GraphicsLayerScope.pushed(offset: Float, width: Float) {
    compositingStrategy = CompositingStrategy.ModulateAlpha
    translationX = offset * width * density * (if (offset > 0f) 0.8f else 0.35f)
    // The old page is nearly gone before the new one is readable; two lists on top of each other are a mess.
    alpha = 1f - if (offset > 0f) ramp(offset, 0.1f, 0.65f) else ramp(-offset, 0f, 0.5f)
}

@Composable
private fun HeldTile(state: ContextMenuState, anchor: Rect) {
    val density = LocalDensity.current.density
    val launcher = state.launcher
    val target = state.overlay.target
    val art: DrawScope.() -> Unit
    val corner: Float
    var label: String? = null
    when (target) {
        is MenuTarget.App -> {
            val app = remember { launcher.app(target.id) } ?: return
            label = app.label
            corner = anchor.height * Tv.IconCorner
            art = { drawTile(app.art.tile) }
        }
        is MenuTarget.Folder -> {
            val folder = remember { launcher.layout.folder(target.folderId) } ?: return
            val minis = remember { folder.apps.mapNotNull { launcher.app(it)?.art?.tile } }
            label = folder.name
            corner = anchor.height * Tv.IconCorner
            art = { drawFolderTile(minis) }
        }
        is MenuTarget.Bar -> return
        is MenuTarget.Title -> {
            // The card is on screen already; loading its artwork again would show.
            val card = remember { launcher.surface.cardOf(target.item.id) }
            val image = card ?: rememberThumbnail(launcher.services.artwork, target.item.artUri, IntSize((anchor.width * density).toInt(), (anchor.height * density).toInt()))
            state.titleArt = image
            state.titleRounded = card != null
            val rounded = remember(image) { image?.let(::RoundedImage) }
            corner = ContextMenuState.TITLE_CORNER
            art = { if (rounded != null) with(rounded) { draw(corner * density) } else drawRoundRect(Color(0xFF3A3A40), cornerRadius = CornerRadius(corner * density)) }
        }
    }
    // The long press that opened the menu lets the tile spring back up.
    val press = remember {
        Moving(
            when (target) {
                is MenuTarget.App -> if (target.folderId == null) launcher.surface.pressOf(target.id) else 1f
                is MenuTarget.Folder -> launcher.surface.pressOf("folder:${target.folderId}")
                is MenuTarget.Title -> 1f
                is MenuTarget.Bar -> 0f
            }
        )
    }
    LaunchedEffect(Unit) { press.animateTo(0f, Motion.release()) }
    val gloss = remember { Gloss(Size(anchor.width * density, anchor.height * density)) }
    Box(
        Modifier.at(anchor).graphicsLayer {
            val p = state.entry.presence.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
            // Once the app opens, the zoom draws the icon.
            alpha = if (launcher.launchSource != null) 0f else if (state.uprooted) ramp(p, 0f, 0.8f) else if (target is MenuTarget.Title) ramp(p, 0f, 0.3f) else 1f
            val s = (if (state.uprooted) mix(0.7f, HELD_SCALE, p) else mix(1f, HELD_SCALE, p)) * (1f - PRESS_DEPTH * press.value)
            scaleX = s
            scaleY = s
        }
    ) {
        Spacer(
            Modifier.matchParentSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = 0.4f * state.entry.presence.value.coerceIn(0f, 1f)
                translationY = 14f * density
            }.drawBehind { drawTileShadow(corner * density) }
        )
        Spacer(Modifier.matchParentSize().drawBehind {
            art()
            with(gloss) { draw(corner * density * 1.12f) }
        })
        if (label != null) {
            TvText(
                label, TvType.Body, align = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).offset(y = 50.dp).requiredWidth((anchor.width + 60).dp).graphicsLayer {
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(state.entry.presence.value, 0.4f, 1f)
                    scaleX = 1f / HELD_SCALE
                    scaleY = 1f / HELD_SCALE
                },
            )
        }
    }
}

/** The baked soft shadow of an element-sized rounded rectangle. */
internal fun DrawScope.drawTileShadow(corner: Float) {
    val pad = size.height * TileBaker.SHADOW_PAD
    drawImage(
        TileBaker.shadow(size.width.toInt(), size.height.toInt(), corner),
        dstOffset = IntOffset(-pad.toInt(), -pad.toInt()),
        dstSize = IntSize((size.width + pad * 2).toInt(), (size.height + pad * 2).toInt()),
        filterQuality = FilterQuality.Low,
    )
}

/** Where the small icons sit in a folder's tile on Home. A folder opens by growing them from here. */
internal object FolderMinis {
    const val COLUMNS = 3
    const val COUNT = 9
    private const val HEIGHT = 0.2278f
    private const val GAP = 0.0625f

    fun rect(index: Int, tile: Rect): Rect {
        val h = tile.height * HEIGHT
        val w = h * tile.width / tile.height
        val gap = tile.height * GAP
        val left = tile.center.x - (w * COLUMNS + gap * (COLUMNS - 1)) / 2
        val top = tile.center.y - (h * 3 + gap * 2) / 2
        return Rect(Offset(left + index % COLUMNS * (w + gap), top + index / COLUMNS * (h + gap)), Size(w, h))
    }
}

/** A focused folder as Home shows it. */
internal fun DrawScope.drawFolderTile(minis: List<ImageBitmap>, corner: Float = Tv.IconCorner) {
    val radius = size.height * corner
    drawRoundRect(Color(0xB3B9B9C0), cornerRadius = CornerRadius(radius))
    drawRoundRect(Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x33FFFFFF))), cornerRadius = CornerRadius(radius))
    drawRim(radius)
    val tile = Rect(Offset.Zero, size)
    minis.take(FolderMinis.COUNT).forEachIndexed { i, image ->
        val r = FolderMinis.rect(i, tile)
        drawImage(
            image, dstOffset = IntOffset(r.left.toInt(), r.top.toInt()), dstSize = IntSize(r.width.toInt(), r.height.toInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}
