package dev.orchard.launcher.ui.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import dev.orchard.launcher.HomeSurface
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayBackdrop
import dev.orchard.launcher.data.Quiet
import dev.orchard.launcher.design.IconGrid
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Movement
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.UiSound
import dev.orchard.launcher.model.addToFolder
import dev.orchard.launcher.model.createFolder
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where focus is on Home, how far the page has scrolled, and edit mode.
 *
 * Tiles live by their key. Whatever changes the layout (carrying an icon, a context menu, an install), [sync] compares
 * the new arrangement with the last one and sends every tile from where it is now to its new place.
 */
@Stable
class HomeState(private val launcher: LauncherState) : HomeSurface {
    /** 0 = the Dock rests at the bottom under the Top Shelf; 1 = the shelf fills the screen and the Dock is gone. */
    val immersion = Moving(0f)

    /** Page scroll in canvas points; 0 = Dock at rest. */
    val scroll = Moving(0f)

    /** 0 at the Dock .. 1 once the first grid row has focus. Drives the background's blur and the shelf sliding away. */
    val depth: Float get() = (scroll.value / geometry.firstScroll(hasDock)).coerceIn(0f, 1f)

    /**
     * How much of the blurred background has replaced the sharp one, 0..1. Two full-screen pictures on top of each other
     * are the most expensive thing on Home, so the change is over well before the page has come to rest.
     */
    val veil: Float get() {
        val t = ((depth - VEIL_FROM) / (VEIL_TO - VEIL_FROM)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Top edge of the Dock's pane at rest, in canvas points. The Top Shelf has the space above it. */
    val dockTop: Float get() = geometry.dockTop

    /** Icons wobble and can be moved. */
    var editing by mutableStateOf(false)
        private set

    /** The tile that is picked up in edit mode. */
    internal var carried by mutableStateOf<String?>(null)
        private set

    /** The tile a carried app hovers over, about to share a folder with it. */
    internal var mergeTarget by mutableStateOf<String?>(null)
        private set

    internal fun isFolder(key: String?): Boolean = tiles[key]?.isFolder == true

    private val columns by derivedStateOf { launcher.settings.perRow }
    internal val icons: IconGrid by derivedStateOf { IconGrid(columns, launcher.shape) }

    /** In Prism this is the sheet with all apps; nothing stands above its Dock. */
    private val isSheet by derivedStateOf { launcher.settings.prism }
    internal val geometry: HomeGeometry by derivedStateOf { HomeGeometry(icons, isSheet) }
    private val map: HomeMap by derivedStateOf { HomeMap.of(launcher.layout, launcher.apps, columns) }

    /** An empty Dock only takes up space while something can be put into it. */
    internal val hasDock: Boolean by derivedStateOf { map.dock.isNotEmpty() || editing }

    /** 0..1 as icons first appear after boot. */
    internal val arrival = Moving(0f)
    private var arrived = false

    /** How strongly icons wobble, and the clock they all wobble to; it only runs while they do. */
    internal val wobble = Moving(0f)
    internal val clock = mutableFloatStateOf(0f)
    private var clockJob: Job? = null

    /** Composed tiles, including those that are shrinking away. */
    internal val composed = mutableStateListOf<HomeTile>()
    private val tiles = HashMap<String, HomeTile>()

    /** What stands under the tiles when they have the focus. */
    internal val names: List<String> get() = tiles.values.map { it.label }

    /** The arrangement the tiles were last sent to. */
    private var shown = HomeMap.Empty

    private var focusKey: String? = null
    private var slot = Slot(0, 0)

    /** The column last chosen sideways; moving through shorter rows comes back to it. */
    private var column = 0
    private var awaited: String? = null
    private var displaced: String? = null
    private var highlighted: AppInfo? = null
    private var pressed: HomeTile? = null
    private var immersed by mutableStateOf(false)
    private var scrollTarget = 0f

    /** The row in view: the focused one, or the one a carried app hovers over. */
    private var viewRow by mutableIntStateOf(0)

    init {
        launcher.scope.launch { snapshotFlow { map }.collect { sync() } }
        launcher.scope.launch { snapshotFlow { isSheet }.drop(1).collect { leaveShelf(); redress() } }
        launcher.scope.launch { snapshotFlow { immersed && !launcher.shelf.canEnter }.collect { if (it) leaveShelf() } }
    }

    // region Keys

    /** Neither in the Top Shelf nor moving apps around: Back has nothing to leave. */
    override val atRest: Boolean get() = !immersed && !editing

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        sync()
        if (phase == KeyPhase.Press) awaited = null
        return when {
            immersed -> shelfKey(key, phase)
            editing -> editKey(key, phase)
            isMove(key, phase) -> moveFocus(key, phase) || key == TvKey.Up && phase == KeyPhase.Press && enterShelf()
            key == TvKey.Select -> {
                press(phase)
                if (phase == KeyPhase.Click) openFocused()
                if (phase == KeyPhase.LongPress) openMenu()
                true
            }
            key == TvKey.Back && phase == KeyPhase.Click -> {
                if (slot.row != shown.first?.row) returnToTop()
                true
            }
            else -> false
        }
    }

    private fun shelfKey(key: TvKey, phase: KeyPhase): Boolean {
        if (launcher.shelf.onKey(key, phase)) return true
        val leaves = key == TvKey.Down && isMove(key, phase) || key == TvKey.Back && phase == KeyPhase.Click
        if (leaves) leaveShelf()
        return leaves
    }

    /** Everything but a direction at an edge is used, so that no button leaves edit mode halfway. */
    private fun editKey(key: TvKey, phase: KeyPhase): Boolean {
        if (isMove(key, phase)) return when {
            mergeTarget != null -> hoverOver(key)
            carried != null -> carry(key)
            else -> moveFocus(key, phase)
        }
        when (key) {
            TvKey.Select -> {
                press(phase)
                when (phase) {
                    KeyPhase.Click -> if (mergeTarget != null) merge() else if (carried != null) drop() else {
                        pickUp()
                        launcher.services.system.playSound(UiSound.Select)
                    }
                    KeyPhase.LongPress -> if (carried != null) toggleMerge() else openMenu()
                    else -> Unit
                }
            }
            TvKey.PlayPause -> if (phase == KeyPhase.Click) { if (carried != null) toggleMerge() else openMenu() }
            TvKey.Back, TvKey.Menu -> if (phase == KeyPhase.Click) { if (mergeTarget != null) cancelMerge() else finishEditing() }
            else -> Unit
        }
        return true
    }

    /** The remote's button travelling down into the tile and back up. */
    private fun press(phase: KeyPhase) {
        pressed?.pressed = false
        pressed = null
        if (phase != KeyPhase.Press) return
        pressed = focusKey?.let { tiles[it] }?.also { it.pressed = true }
    }

    private fun openFocused() {
        val key = focusKey ?: return
        val from = rectOf(key) ?: destinationOf(key) ?: return
        when (val node = shown.nodeAt(slot)) {
            is GridNode.App -> launcher.app(node.id)?.let { launcher.launch(it, from, pressed = pressOf(key)) }
            is GridNode.Folder -> launcher.open(Overlay.Folder(node.folderId, from))
            null -> Unit
        }
    }

    private fun openMenu() {
        val from = focusKey?.let { rectOf(it) ?: destinationOf(it) } ?: return
        val target = when (val node = shown.nodeAt(slot)) {
            is GridNode.App -> MenuTarget.App(node.id)
            is GridNode.Folder -> MenuTarget.Folder(node.folderId)
            null -> return
        }
        launcher.open(Overlay.ContextMenu(target, from))
    }

    // endregion

    // region Focus

    private fun moveFocus(direction: TvKey, phase: KeyPhase): Boolean {
        val to = shown.step(slot, direction, column) ?: return false
        if (to.row == slot.row) column = to.column
        focusSlot(to, held = phase == KeyPhase.Repeat)
        return true
    }

    private fun focusSlot(to: Slot, held: Boolean = false) {
        focusKey = shown.nodeAt(to)?.key
        slot = to
        settle(Motion.scroll(), held)
    }

    /** The other look has its tiles in other places, and icons of another shape on them. */
    private fun redress() {
        sync()
        for (node in shown.nodes) tiles[node.key]?.let { dress(it, node, shown) }
        highlighted = null
        settle(Motion.scroll(), snap = true)
    }


    /** Brings everything that depends on focus in line with it: the tiles' states, the page and the Top Shelf. */
    private fun settle(spec: Movement, held: Boolean = false, snap: Boolean = false) {
        val focus = focusKey.takeIf { !immersed }
        for (tile in tiles.values) {
            tile.focused = tile.key == focus
            tile.lifted = tile.key == carried
            tile.hovering = tile.lifted && mergeTarget != null
            send(tile, homeOf(tile.key), spec, snap)
        }
        viewRow = (mergeTarget?.let { shown.slotOf(it) } ?: slot).row
        val to = geometry.scrollFor(viewRow, shown.gridRows, hasDock, editing)
        if (to != scrollTarget || snap) {
            scrollTarget = to
            // A held direction outruns the page's usual spring; a stiffer one keeps the focused row on screen.
            if (snap) scroll.snapTo(to) else scroll.moveTo(to, if (held) Motion.fastPage() else Motion.page(), launcher.scope)
        }
        if (slot.row == 0) highlight(shown.dock.getOrNull(slot.column)?.id)
        else if (!editing && highlighted?.id !in shown.dock.map { it.id }) highlight(shown.dock.firstOrNull()?.id)
    }

    /** The Dock app whose titles the Top Shelf shows. It stays while focus is in the grid. */
    private fun highlight(id: String?) {
        val app = id?.let { launcher.app(it) }
        if (app === highlighted || isSheet) return
        highlighted = app
        launcher.shelf.show(app)
    }

    /** Back to the first Dock icon, scrolling and leaving edit mode as needed. */
    override fun returnToTop() {
        sync()
        finishEditing()
        leaveShelf()
        column = 0
        shown.first?.let { focusSlot(it) }
    }

    /** Moves focus to a tile, scrolling to it; used after an overlay changed the layout. */
    override fun focus(key: String) {
        sync()
        val on = if (key in shown) key else shown.folderHolding(key)
        // The store may still be working on the change that brings it here.
        awaited = key.takeIf { on != key }
        val to = on?.let { shown.slotOf(it) } ?: return
        column = to.column
        focusSlot(to)
    }

    /** Where a tile currently is on the canvas, in px at focus scale 1, or null when off screen. */
    override fun rectOf(key: String): Rect? {
        val tile = tiles[key] ?: return null
        val at = tile.position.value
        val top = at.y + pageOffset
        if (tile !in composed || top >= Tv.CanvasHeight || top + icons.iconHeight <= 0f) return null
        return rectAt(Offset(at.x, top))
    }

    /** How far a tile is pressed in, 0..1. */
    override fun pressOf(key: String): Float = tiles[key]?.motion?.press?.value ?: 0f

    /** Where a tile will be once the page has stopped; for a press that comes while it is still scrolling into view. */
    private fun destinationOf(key: String): Rect? = tiles[key]?.let { rectAt(it.target - Offset(0f, scrollTarget)) }

    private fun rectAt(topLeft: Offset) = Rect(topLeft * density, Size(icons.iconWidth, icons.iconHeight) * density)

    override fun cardOf(itemId: String): ImageBitmap? = launcher.shelf.focusedCard?.takeIf { it.item.id == itemId }?.art

    /** Prism: the top bar has focus, and no tile. */
    internal var barFocused by mutableStateOf(false)
    internal val away: Boolean get() = barFocused && isSheet

    /** Middle of the focused tile, in points from the left. */
    internal val focusedX: Float get() = focusKey?.let { tiles[it] }?.let { it.target.x + icons.iconWidth / 2f } ?: 0f

    /** Prism: focus comes in from above, onto the first app that is not in the Dock. */
    internal fun enterSheet() {
        sync()
        column = 0
        focusSlot(if (shown.grid.isNotEmpty()) Slot(1, 0) else shown.first ?: return)
    }

    // endregion

    // region Top Shelf

    private fun enterShelf(): Boolean {
        if (isSheet || slot.row != 0 || !launcher.shelf.canEnter) return false
        launcher.shelf.enter()
        immersed = true
        settle(Motion.scroll())
        immersion.moveTo(1f, Motion.scroll(), launcher.scope)
        return true
    }

    private fun leaveShelf() {
        if (!immersed) return
        launcher.shelf.exit()
        immersed = false
        settle(Motion.scroll())
        immersion.moveTo(0f, Motion.scroll(), launcher.scope)
    }

    // endregion

    // region Edit mode

    /** Icons start to wobble and the tile with this key (GridNode.key, or an app id in the Dock) is picked up. */
    override fun beginEditing(key: String) {
        sync()
        leaveShelf()
        editing = true
        focus(key)
        awaited = null
        if (key == focusKey) pickUp()
        launcher.scope.launch { wobble.animateTo(if (launcher.settings.reduceMotion) 0.3f else 1f, Motion.focusOut()) }
        if (clockJob?.isActive == true) return
        clockJob = launcher.scope.launch {
            val start = withFrameNanos { it }
            do { withFrameNanos { clock.floatValue = (it - start) / 1e9f } } while (editing || wobble.value > 0f)
        }
    }

    /** Drops what is carried and lets the wobble run out. */
    internal fun finishEditing() {
        if (!editing) return
        cancelMerge()
        carried = null
        displaced = null
        editing = false
        settle(Motion.reflow())
        launcher.scope.launch { wobble.animateTo(0f, Motion.focusOut()) }
    }

    private fun pickUp() {
        carried = focusKey ?: return
        displaced = null
        settle(Motion.scroll())
    }

    private fun drop() {
        carried = null
        displaced = null
        launcher.services.system.playSound(UiSound.Select)
        settle(Motion.scroll())
    }

    private fun carry(direction: TvKey): Boolean {
        val key = carried ?: return false
        val before = (launcher.services.layout.layout.value ?: return false).fitDock(columns)
        val after = before.carry(key, direction, column, columns, displaced) ?: return false
        displaced = when {
            key !in after.dock -> null
            key in before.dock -> displaced
            else -> before.dock.lastOrNull { it !in after.dock }
        }
        if (direction == TvKey.Left || direction == TvKey.Right) {
            val inDock = after.dock.indexOf(key)
            column = if (inDock >= 0) inDock else after.grid.indexOfFirst { it.key == key } % columns
        }
        launcher.services.layout.update { after }
        return true
    }

    /**
     * There is no finger to hold an icon over another one, so a folder takes a step of its own: the carried app stops
     * pushing others aside and hovers over its neighbour, directions choose another, and Select drops it in.
     */
    private fun toggleMerge() {
        val from = carried?.let { shown.slotOf(it) } ?: return
        if (mergeTarget != null) return cancelMerge()
        val isApp = shown.nodeAt(from) is GridNode.App
        val target = NeighbourOrder.firstNotNullOfOrNull { shown.step(from, it, from.column)?.takeIf { slot -> slot.row > 0 } }
        if (isApp && target != null) hoverAt(target) else launcher.hint.edge()
    }

    private fun hoverOver(direction: TvKey): Boolean {
        val from = mergeTarget?.let { shown.slotOf(it) } ?: return false
        val own = carried?.let { shown.slotOf(it) }
        var to = shown.step(from, direction, from.column) ?: return false
        if (to == own) to = shown.step(to, direction, to.column) ?: return false
        if (to.row == 0) return false
        hoverAt(to)
        return true
    }

    private fun hoverAt(slot: Slot) {
        unwrap()
        mergeTarget = shown.nodeAt(slot)?.key
        tiles[mergeTarget]?.let { tile ->
            tile.wrapped = true
            launcher.scope.launch { tile.wrap.animateTo(1f, Motion.panelIn()) }
        }
        tiles[carried]?.let { tile -> launcher.scope.launch { tile.size.animateTo(HOVER_SIZE, Motion.reflow()) } }
        settle(Motion.reflow())
    }

    private fun unwrap() {
        val tile = mergeTarget?.let { tiles[it] } ?: return
        launcher.scope.launch {
            tile.wrap.animateTo(0f, Motion.panelOut())
            tile.wrapped = false
        }
    }

    private fun cancelMerge() {
        if (mergeTarget == null) return
        unwrap()
        mergeTarget = null
        tiles[carried]?.let { tile -> launcher.scope.launch { tile.size.animateTo(1f, Motion.reflow()) } }
        settle(Motion.reflow())
    }

    private fun merge() {
        val app = carried ?: return
        val target = mergeTarget?.let { shown.slotOf(it) }?.let { shown.nodeAt(it) } ?: return
        carried = null
        displaced = null
        mergeTarget = null
        launcher.services.system.playSound(UiSound.Select)
        when (target) {
            is GridNode.App -> {
                val folder = GridNode.Folder(UUID.randomUUID().toString(), NEW_FOLDER, listOf(target.id, app))
                awaited = folder.key
                launcher.services.layout.update { it.createFolder(folder.folderId, folder.name, target.id, app) }
            }
            is GridNode.Folder -> {
                awaited = target.key
                tiles[target.key]?.let { tile ->
                    launcher.scope.launch {
                        tile.wrap.animateTo(0f, Motion.release())
                        tile.wrapped = false
                    }
                }
                launcher.services.layout.update { it.addToFolder(target.folderId, app) }
            }
        }
    }

    // endregion

    // region Tiles

    /** Sends tiles where the current layout wants them. Cheap when nothing has changed. */
    private fun sync() {
        val next = map
        if (next === shown) return
        val before = shown
        shown = next
        repairFocus(before)

        for (node in next.nodes) dress(tiles[node.key] ?: create(node, before), node, before)
        for (node in before.nodes) if (node.key !in next) dismiss(node.key)
        // Rows in view must be there at once; stream() brings the others.
        for (tile in tiles.values) if (abs(next.slotOf(tile.key)!!.row - slot.row) <= 1) compose(tile)
        settle(Motion.reflow(), snap = before.columns != next.columns || !arrived)
    }

    private fun repairFocus(before: HomeMap) {
        val next = shown
        if (carried?.let { it in next } == false) {
            mergeTarget?.let { tiles[it] }?.let { unwrap() }
            mergeTarget = null
            carried = null
        }
        if (mergeTarget?.let { it in next } == false) cancelMerge()
        val wanted = awaited?.takeIf { it in next }
        if (wanted != null) awaited = null
        val key = wanted ?: focusKey?.takeIf { it in next }
        val to = when {
            before.isEmpty -> next.first
            key != null -> next.slotOf(key)
            else -> next.nearest(slot)
        } ?: Slot(0, 0)
        // Carrying an icon through short rows must not change the column it aims for.
        if (to != slot && carried == null) column = to.column
        slot = to
        focusKey = next.nodeAt(to)?.key
    }

    private fun create(node: GridNode, before: HomeMap): HomeTile {
        val row = shown.slotOf(node.key)!!.row
        val source = before.folderHolding(node.key)
        val around = (node as? GridNode.Folder)?.apps?.firstOrNull { it in before }
        val tile = when {
            // An app taken out of a folder grows out of its place in there.
            source != null && tiles[source] != null ->
                HomeTile(node.key, tiles.getValue(source).position.value + insideFolder(node.key, before), presence = 1f, size = FolderArt.SCALE)
            // A folder takes over from the outline that has already formed around the first of its apps.
            around != null && tiles[around] != null -> tiles.getValue(around).let {
                if (it.wrapped) HomeTile(node.key, it.position.value, presence = 1f, size = WRAP_SIZE)
                else HomeTile(node.key, it.position.value, presence = 0.4f, size = 1f)
            }
            else -> HomeTile(node.key, homeOf(node.key), presence = if (!arrived && row > ROWS_ON_SCREEN) 1f else 0f, size = 1f)
        }
        tiles[node.key] = tile
        if (arrived) launcher.scope.launch {
            launch { tile.size.animateTo(1f, Motion.reflow()) }
            tile.presence.animateTo(1f, Motion.panelIn())
        }
        return tile
    }

    private fun dress(tile: HomeTile, node: GridNode, before: HomeMap) {
        when (node) {
            is GridNode.App -> {
                val app = launcher.app(node.id) ?: return
                tile.label = app.label
                tile.image = launcher.face(app)
            }
            is GridNode.Folder -> {
                tile.label = node.name
                tile.isFolder = true
                val icons = node.apps.take(FolderArt.SHOWN).mapNotNull { launcher.app(it)?.let(launcher::face) }
                if (icons == tile.baked) return
                tile.baked = icons
                launcher.scope.launch { repaint(tile, icons, landing = node.apps.any { it in before }) }
            }
        }
    }

    /** Dissolves a folder's picture into one of [icons]; apps that are still flying in land on it first. */
    private suspend fun repaint(tile: HomeTile, icons: List<ImageBitmap>, landing: Boolean) {
        val image = withContext(Quiet) { FolderArt.of(this@HomeState.icons.shape).bake(icons) }
        if (tile.baked !== icons) return
        if (!arrived || tile !in composed) {
            tile.swap.snapTo(1f)
            tile.image = image
            return
        }
        tile.outgoing = tile.image
        tile.swap.snapTo(0f)
        tile.image = image
        if (landing) delay(LANDING_MS)
        tile.swap.animateTo(1f, Motion.fade(200))
        tile.outgoing = null
    }

    /** Shrinks a tile away: on the spot, or into its place in the folder that took its app. */
    private fun dismiss(key: String) {
        val tile = tiles.remove(key) ?: return
        tile.focused = false
        if (tile !in composed) return
        val folder = shown.folderHolding(key)?.let(::homeOf)
        launcher.scope.launch {
            if (folder != null) {
                tile.leaving = true
                if (tile.wrapped) {
                    launch { tile.wrap.animateTo(2f, Motion.reflow()) }
                    launch { tile.position.animateTo(folder, Motion.reflow()) }
                } else {
                    launch { tile.size.animateTo(FolderArt.SCALE, Motion.reflow()) }
                    launch { tile.position.animateTo(folder + insideFolder(key, shown), Motion.reflow()) }
                }
                delay(LANDING_MS)
            }
            tile.presence.animateTo(0f, Motion.panelOut())
            composed.remove(tile)
        }
    }

    /** From a folder's place to that of [appId] in its picture, in points. */
    private fun insideFolder(appId: String, map: HomeMap): Offset {
        val apps = map.grid.firstNotNullOfOrNull { node -> (node as? GridNode.Folder)?.apps?.takeIf { appId in it } } ?: return Offset.Zero
        val at = FolderArt.of(icons.shape).offset(apps.indexOf(appId))
        return Offset(at.x * icons.iconWidth, at.y * icons.iconHeight)
    }

    /** A hovering app sits a little off centre, so that the one below stays recognisable. */
    private val hoverOffset get() = Offset(icons.iconWidth * 0.17f, icons.iconHeight * 0.2f)

    private fun homeOf(key: String): Offset {
        val target = mergeTarget
        if (key == carried && target != null) {
            return geometry.place(shown.slotOf(target) ?: slot, hasDock, dockFocused = false) + hoverOffset
        }
        return geometry.place(shown.slotOf(key) ?: slot, hasDock, dockFocused = slot.row == 0 && !immersed && target == null)
    }

    private fun send(tile: HomeTile, to: Offset, spec: Movement, snap: Boolean) {
        if (tile.target == to) return
        val jump = snap || tile !in composed
        if (!jump && tile.key != carried && abs(to.y - tile.target.y) > icons.iconHeight / 2f) tile.crossing = true
        tile.target = to
        when {
            jump -> { tile.position.snapTo(to); tile.crossing = false }
            tile.crossing -> launcher.scope.launch {
                tile.position.animateTo(to, spec)
                tile.crossing = false
            }
            else -> tile.position.moveTo(to, spec, launcher.scope)
        }
    }

    private fun compose(tile: HomeTile) {
        if (tiles[tile.key] === tile && tile !in composed) composed += tile
    }

    // endregion

    // region Drawing

    /** 1 at rest; 0 once the overlay of an open folder has taken over from its tile. */
    internal fun inPlace(tile: HomeTile): Float {
        if (!tile.isFolder) return 1f
        val open = launcher.overlays.firstOrNull { "folder:${(it.overlay as? Overlay.Folder)?.folderId}" == tile.key } ?: return 1f
        return 1f - (open.presence.value / 0.15f).coerceIn(0f, 1f)
    }

    /** Canvas px per point. */
    internal var density = 1f

    /** Distance from page to canvas coordinates, in points. */
    internal val pageOffset: Float get() = immersion.value * (Tv.CanvasHeight - geometry.dockTop + 24f) - scroll.value

    /** Icons cascade in once Home is first visible. Nothing waits for it. */
    internal suspend fun arrive() {
        if (arrived) return
        snapshotFlow { launcher.topOverlay?.backdrop != OverlayBackdrop.Opaque && !map.isEmpty }.first { it }
        sync()
        arrived = true
        launcher.scope.launch { arrival.animateTo(1f, Motion.fade(420)) }
        for (tile in tiles.values) {
            val slot = shown.slotOf(tile.key) ?: continue
            if (slot.row > ROWS_ON_SCREEN) continue
            launcher.scope.launch {
                if (!launcher.settings.reduceMotion) delay(slot.row * 90L + slot.column * 32L)
                tile.presence.animateTo(1f, Motion.panelIn())
            }
        }
    }

    /** Composes tiles a few per frame, nearest first, so that no single frame pays for a whole row of new icons. */
    internal suspend fun stream() {
        snapshotFlow { viewRow to map }.collectLatest { (row, _) ->
            fun distance(tile: HomeTile) = shown.slotOf(tile.key)?.let { abs(it.row - row) } ?: Int.MAX_VALUE
            val near = tiles.values.filter { it !in composed && distance(it) <= ROWS_AHEAD }.sortedBy(::distance)
            val (soon, later) = near.partition { distance(it) <= ROWS_SOON }
            for (batch in soon.chunked(TILES_PER_FRAME)) {
                withFrameNanos { }
                batch.forEach(::compose)
            }
            // Nobody sees these yet, and while the page moves every frame has better things to do.
            for (tile in later) {
                snapshotFlow { scroll.isRunning }.first { !it }
                withFrameNanos { }
                compose(tile)
            }
            // Only once everything has come to rest, and far away: composing them again costs more than keeping them.
            delay(1_500)
            composed.removeAll { it.key in tiles && distance(it) > ROWS_KEPT }
        }
    }

    // endregion

    private companion object {
        const val NEW_FOLDER = "New Folder"
        const val ROWS_ON_SCREEN = 2
        const val ROWS_SOON = 2
        const val ROWS_AHEAD = 4
        const val ROWS_KEPT = 8
        const val TILES_PER_FRAME = 2
        const val HOVER_SIZE = 0.54f
        const val VEIL_FROM = 0.03f
        const val VEIL_TO = 0.72f

        /** After this long an app on its way into a folder is as good as there. */
        const val LANDING_MS = 170L
        val NeighbourOrder = listOf(TvKey.Right, TvKey.Left, TvKey.Down, TvKey.Up)
    }
}
