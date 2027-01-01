package dev.orchard.launcher.ui.overlay

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.MenuTarget
import dev.orchard.launcher.Overlay
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.AppTile
import dev.orchard.launcher.design.GlassTint
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.ui.prism.PanelTint
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.MovingOffset
import dev.orchard.launcher.design.MovingRect
import dev.orchard.launcher.design.TileMotion
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.GridNode
import dev.orchard.launcher.model.addToFolder
import dev.orchard.launcher.model.folder
import dev.orchard.launcher.model.moveOutOfFolder
import dev.orchard.launcher.model.renameFolder
import kotlin.math.min
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** An open folder: its apps, where focus is among them, renaming, and rearranging. */
@Stable
class FolderState(val launcher: LauncherState, val entry: OverlayEntry, val overlay: Overlay.Folder) : KeyTarget {
    private var lastKnown = launcher.layout.folder(overlay.folderId)

    /** Stays available while the overlay closes after its last app left. */
    val folder: GridNode.Folder? get() = launcher.layout.folder(overlay.folderId)?.also { lastKnown = it } ?: lastKnown

    /** App order while an icon is being moved; written to the layout when it is dropped. */
    private var draft by mutableStateOf<List<String>?>(null)
    val apps: List<AppInfo> get() = (draft ?: folder?.apps).orEmpty().mapNotNull(launcher::app)

    private var focusIndex by mutableIntStateOf(0)
    val index: Int get() = focusIndex.coerceIn(0, (apps.size - 1).coerceAtLeast(0))
    var nameFocused by mutableStateOf(false)
        private set
    var pressed by mutableStateOf(false)
        private set
    var renaming by mutableStateOf(false)
        private set

    /** Icons wobble and Select picks them up. */
    var editing by mutableStateOf(false)
        private set
    var lifted by mutableStateOf<String?>(null)
        private set

    /** Px per point; set once laid out. */
    internal var density = 1f

    /** Each icon's focus and press, by app id. */
    internal val motions = HashMap<String, TileMotion>()
    internal val geometry: FolderGeometry get() = FolderGeometry(apps.size, launcher.iconGrid.iconWidth, launcher.shape.aspect)

    /** The first row on show. */
    internal var topRow by mutableIntStateOf(0)
        private set

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (isMove(key, phase)) return if (lifted != null) carry(key) else move(key)
        return when (key) {
            TvKey.Select -> {
                when (phase) {
                    KeyPhase.Press -> pressed = true
                    KeyPhase.Release -> pressed = false
                    KeyPhase.Click -> {
                        // Once an app is opening, the button's release no longer arrives here.
                        pressed = false
                        select()
                    }
                    KeyPhase.LongPress -> openMenu()
                    else -> Unit
                }
                true
            }
            TvKey.Back, TvKey.PlayPause -> if (phase == KeyPhase.Click && editing) { finishEditing(); true } else editing
            else -> false
        }
    }

    private fun move(key: TvKey): Boolean {
        val columns = geometry.columns
        if (nameFocused) {
            if (key != TvKey.Down) return false
            nameFocused = false
            return true
        }
        val next = when (key) {
            TvKey.Left -> if (index % columns > 0) index - 1 else return false
            TvKey.Right -> if (index % columns < columns - 1 && index < apps.lastIndex) index + 1 else return false
            TvKey.Up -> if (index >= columns) index - columns else {
                if (editing) return false
                nameFocused = true
                return true
            }
            // A shorter last row still catches focus coming down from beyond its end.
            else -> if (index / columns < apps.lastIndex / columns) min(index + columns, apps.lastIndex) else return false
        }
        focus(next)
        return true
    }

    private fun focus(at: Int) {
        focusIndex = at
        val row = at / geometry.columns
        topRow = topRow.coerceIn((row - FolderGeometry.VISIBLE_ROWS + 1).coerceAtLeast(0), row)
    }

    private fun select() {
        when {
            nameFocused -> beginRenaming()
            editing -> if (lifted == null) lift() else drop()
            else -> apps.getOrNull(index)?.let { launcher.launch(it, tileRect(index), pressed = motions[it.id]?.press?.value ?: 0f) }
        }
    }

    private fun openMenu() {
        if (nameFocused || editing) return
        val app = apps.getOrNull(index) ?: return
        pressed = false
        launcher.open(Overlay.ContextMenu(MenuTarget.App(app.id, overlay.folderId), tileRect(index)))
    }

    /** Where tile [i] is on the canvas, in px at focus scale 1. */
    fun tileRect(i: Int): Rect = geometry.tile(i).translate(0f, -topRow * geometry.rowPitch) * density

    // region Rearranging

    /** Icons start to wobble with [id] picked up. */
    fun beginEditing(id: String) {
        val at = apps.indexOfFirst { it.id == id }
        if (at < 0) return
        nameFocused = false
        focus(at)
        editing = true
        lift()
    }

    private fun lift() {
        lifted = apps.getOrNull(index)?.id
        draft = apps.map { it.id }
    }

    private fun carry(key: TvKey): Boolean {
        val id = lifted ?: return false
        val columns = geometry.columns
        val to = when (key) {
            TvKey.Left -> index - 1
            TvKey.Right -> index + 1
            TvKey.Up -> if (index < columns) { carryOut(id); return true } else index - columns
            else -> if (index / columns < apps.lastIndex / columns) min(index + columns, apps.lastIndex) else return false
        }
        if (to !in apps.indices) return false
        draft = draft.orEmpty().toMutableList().apply { add(to, removeAt(index)) }
        focus(to)
        return true
    }

    /** Lifted past the top row: the icon leaves the folder and goes on wobbling on Home. */
    private fun carryOut(id: String) {
        editing = false
        lifted = null
        draft = null
        launcher.services.layout.update { it.moveOutOfFolder(id) }
        launcher.close(entry)
        launcher.scope.launch {
            snapshotFlow { launcher.layout }.first { it == launcher.services.layout.layout.value }
            launcher.surface.beginEditing(id)
        }
    }

    private fun drop() {
        val id = lifted ?: return
        val to = index
        lifted = null
        launcher.services.layout.update { it.addToFolder(overlay.folderId, id, to) }
        launcher.scope.launch {
            snapshotFlow { launcher.layout }.first { it == launcher.services.layout.layout.value }
            if (lifted == null) draft = null
        }
    }

    private fun finishEditing() {
        drop()
        editing = false
    }

    // endregion

    // region Renaming

    fun beginRenaming() {
        nameFocused = true
        renaming = true
        launcher.takeText(true)
    }

    /** An empty [name] keeps the old one. */
    fun finishRenaming(name: String?) {
        if (!renaming) return
        renaming = false
        pressed = false
        launcher.takeText(false)
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isNotEmpty()) launcher.services.layout.update { it.renameFolder(overlay.folderId, trimmed) }
    }

    // endregion
}

/** Where everything goes for a folder of [count] apps, in points. */
internal class FolderGeometry(count: Int, iconWidth: Float, aspect: Float = Tv.IconAspect) {
    val columns = count.coerceIn(1, MAX_COLUMNS)
    val rows = (count + columns - 1) / columns

    /**
     * The tile's small icons grow into place. A wider folder is arranged differently from its tile, so there the whole
     * panel unfolds as one picture.
     */
    val unfolds = columns <= FolderMinis.COLUMNS
    private val tileWidth = min(iconWidth, 280f)
    private val tileHeight = tileWidth / aspect
    private val columnPitch = tileWidth + COLUMN_GAP
    val rowPitch = tileHeight + ROW_GAP
    val scrolls = rows > VISIBLE_ROWS
    val panel: Rect

    init {
        val shown = min(rows, VISIBLE_ROWS)
        val width = (columns * columnPitch - COLUMN_GAP + 2 * PAD_X).coerceAtLeast(MIN_WIDTH)
        val height = PAD_TOP + shown * rowPitch - ROW_GAP + PAD_BOTTOM + if (scrolls) PEEK else 0f
        val top = (Canvas.height - height - NAME_HEIGHT - NAME_GAP) / 2 + NAME_HEIGHT + NAME_GAP
        panel = Rect(Offset((Canvas.width - width) / 2, top), Size(width, height))
    }

    private val startX = Canvas.center.x - (columns * columnPitch - COLUMN_GAP) / 2

    fun tile(index: Int) = Rect(
        Offset(startX + index % columns * columnPitch, panel.top + PAD_TOP + index / columns * rowPitch),
        Size(tileWidth, tileHeight),
    )

    companion object {
        const val MAX_COLUMNS = 5
        const val VISIBLE_ROWS = 3
        const val RADIUS = 64f
        const val NAME_HEIGHT = 84f
        const val NAME_GAP = 32f
        private const val MIN_WIDTH = 760f
        private const val COLUMN_GAP = 44f
        private const val ROW_GAP = 88f
        private const val PAD_X = 76f
        private const val PAD_TOP = 60f

        /** A focused icon's name ends 58 points below it and has to stay on the glass. */
        private const val PAD_BOTTOM = 92f

        /** How much of the next row shows when there are more than fit. */
        private const val PEEK = 60f
    }
}

@Composable
fun FolderOverlay(state: FolderState) {
    val launcher = state.launcher
    val density = LocalDensity.current.density
    state.density = density
    val tile = remember { (state.overlay.anchor * (1f / density)).focused() }
    // The click that opened the folder is still in its tile.
    val press = remember { Moving(launcher.surface.pressOf("folder:${state.overlay.folderId}")) }
    LaunchedEffect(Unit) { press.animateTo(0f, Motion.release()) }

    /** The folder's tile on Home, where everything folds into. */
    val anchor = remember { { if (press.value == 0f) tile else tile.scaledBy(1f - PRESS_DEPTH * press.value) } }
    val apps = state.apps
    val geometry = remember(apps.size, launcher.iconGrid) { state.geometry }

    LaunchedEffect(state) {
        snapshotFlow { launcher.layout.folder(state.overlay.folderId) }.first { it == null }
        launcher.close(state.entry)
    }

    val panel = remember { MovingRect(geometry.panel) }
    val scroll = remember { Moving(0f) }
    LaunchedEffect(geometry) { panel.animateTo(geometry.panel, Motion.reflow()) }
    LaunchedEffect(state.topRow, geometry) { scroll.animateTo(state.topRow * geometry.rowPitch, Motion.scroll()) }

    /** 0 = folded into the tile on Home, 1 = open. */
    val open = remember { { if (launcher.settings.reduceMotion) 1f else state.entry.presence.value } }
    val wobble = if (state.editing && !launcher.settings.reduceMotion) rememberSeconds() else null

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            // Steps forward while one of its apps opens, like Home does.
            val zoom = launcher.launchProgress.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = if (zoom >= 1f) 0f else 1f
            val s = 1f + 0.14f * zoom
            scaleX = s
            scaleY = s
        }
    ) {
        Box(
            Modifier
                .morphingPane { panel.value }
                .graphicsLayer {
                    val full = panel.value
                    val now = lerp(anchor(), full, open())
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = (now.left - full.left) * density
                    translationY = (now.top - full.top) * density
                    scaleX = now.width / full.width
                    scaleY = now.height / full.height
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = ramp(state.entry.presence.value, 0f, 0.15f)
                }
                .glass(FolderGeometry.RADIUS.dp, origin = { panel.value.topLeft * density }, tint = if (state.entry.prism) PanelTint else GlassTint.Regular, refraction = 28.dp)
        )
        FoldedTile(state, geometry, tile, anchor, open) { panel.value }
        FolderName(state, geometry, anchor, open)
        Box(
            Modifier.fillMaxSize().drawWithContent {
                if (!geometry.scrolls) return@drawWithContent drawContent()
                val pane = lerp(anchor(), panel.value, open()) * density
                clipRect(pane.left, pane.top, pane.right, pane.bottom) { this@drawWithContent.drawContent() }
            }
        ) {
            apps.forEachIndexed { i, app ->
                key(app.id) {
                    FolderTile(state, app, i, geometry, anchor, open, { scroll.value }, wobble)
                }
            }
        }
    }
}

/** The tile the folder opens from, which turns into the glass panel. */
@Composable
private fun FoldedTile(state: FolderState, geometry: FolderGeometry, tile: Rect, anchor: () -> Rect, open: () -> Float, panel: () -> Rect) {
    // In a narrow folder the real icons already lie where the small ones were.
    val apps = state.apps
    val minis = remember(apps) { if (geometry.unfolds) emptyList() else apps.take(FolderMinis.COUNT).map(state.launcher::face) }
    Spacer(
        Modifier.at(tile).graphicsLayer {
            val now = lerp(anchor(), panel(), open())
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = (now.left - tile.left) * density
            translationY = (now.top - tile.top) * density
            scaleX = now.width / tile.width
            scaleY = now.height / tile.height
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = 1f - ramp(state.entry.presence.value, 0f, 0.3f)
        }.drawBehind { drawFolderTile(minis, state.launcher.shape.corner) }
    )
}

@Composable
private fun FolderTile(
    state: FolderState, app: AppInfo, index: Int, geometry: FolderGeometry, anchor: () -> Rect,
    open: () -> Float, scroll: () -> Float, wobble: State<Float>?,
) {
    val rest = geometry.tile(index)
    val place = remember { MovingOffset(rest.topLeft) }
    LaunchedEffect(rest) { place.animateTo(rest.topLeft, Motion.reflow()) }
    // Focus lets go as the folder starts to close, so that its icon arrives as small as the others.
    val focused = state.index == index && !state.nameFocused && !state.entry.closing
    val motion = remember { state.motions.getOrPut(app.id) { TileMotion() } }
    val lifted = state.lifted == app.id

    Box(
        Modifier.zIndex(if (lifted) 2f else if (focused) 1f else 0f).graphicsLayer {
            val here = Rect(place.value - Offset(0f, scroll()), rest.size)
            val folded = if (geometry.unfolds) FolderMinis.rect(index, anchor()) else here.mapped(geometry.panel, anchor())
            val p = open()
            val grown = 1f + (Tv.FocusScale - 1f) * motion.focus.value
            val now = lerp(folded, here, p).scaledBy(mix(1f / grown, 1f, ramp(p, 0f, 0.4f)))
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = now.left * density
            translationY = now.top * density
            scaleX = now.width / here.width
            scaleY = now.height / here.height
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = if (geometry.unfolds) 1f else ramp(state.entry.presence.value, 0f, 0.25f)
        }
    ) {
        AppTile(
            art = state.launcher.face(app), label = app.label, focused = focused, width = rest.width.dp, height = rest.height.dp, corner = (rest.height * state.launcher.shape.corner).dp,
            pressed = focused && state.pressed, lifted = lifted, jiggle = wobble, jiggleSeed = index, motion = motion,
        )
    }
}

@Composable
private fun FolderName(state: FolderState, geometry: FolderGeometry, anchor: () -> Rect, open: () -> Float) {
    val name = state.folder?.name.orEmpty()
    val focus = remember { Moving(0f) }
    LaunchedEffect(state.nameFocused) { focus.animateTo(if (state.nameFocused) 1f else 0f, if (state.nameFocused) Motion.focusIn() else Motion.focusOut()) }
    val press = remember { Moving(0f) }
    val pressed = state.pressed && state.nameFocused
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    val top = remember { Moving(geometry.panel.top) }
    LaunchedEffect(geometry) { top.animateTo(geometry.panel.top, Motion.reflow()) }

    Box(
        Modifier.fillMaxWidth().graphicsLayer {
            val p = open()
            val rest = top.value - FolderGeometry.NAME_GAP - FolderGeometry.NAME_HEIGHT
            translationX = (1f - p) * (anchor().center.x - Canvas.center.x) * density
            translationY = mix(anchor().top - FolderGeometry.NAME_HEIGHT, rest, p) * density
            val s = mix(0.4f, 1f, p) * (1f - 0.04f * press.value) * (1f + 0.04f * focus.value)
            scaleX = s
            scaleY = s
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = ramp(state.entry.presence.value, 0.3f, 0.95f)
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .drawBehind { drawRoundRect(TvColors.Focus, cornerRadius = CornerRadius(size.height / 2), alpha = focus.value.coerceIn(0f, 1f) * if (state.renaming) 0.16f else 1f) }
                .semantics {
                    contentDescription = name
                    selected = state.nameFocused
                }
                .padding(horizontal = 40.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (state.renaming) NameField(state, name)
            else TvText(name, TvType.Title2, color = { lerp(Color.White, TvColors.OnFocus, focus.value.coerceIn(0f, 1f)) })
        }
    }
}

/** The one place in the launcher that uses the system's text input, and with it Compose focus. */
@Composable
private fun NameField(state: FolderState, name: String) {
    var value by remember { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun done(text: String?) {
        keyboard?.hide()
        state.finishRenaming(text)
    }
    BackHandler { done(value.text) }
    // The Home button closes the folder from under it.
    DisposableEffect(Unit) { onDispose { state.finishRenaming(null) } }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        // The window has only just begun to accept a keyboard; Android learns of it with the next frame.
        repeat(3) { withFrameNanos {} }
        keyboard?.show()
    }
    BasicTextField(
        value = value,
        onValueChange = { value = it.copy(text = it.text.take(28)) },
        modifier = Modifier.focusRequester(focus).onPreviewKeyEvent {
            // The keyboard keeps directions to itself while it is up; one arriving here means it has gone.
            val leaves = it.key == Key.DirectionDown || it.key == Key.DirectionUp || it.key == Key.DirectionCenter
            if (leaves && it.type == KeyEventType.KeyUp) done(value.text)
            leaves
        },
        singleLine = true,
        textStyle = TvType.Title2.copy(color = Color.White, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(TvColors.Blue),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { done(value.text) }),
    )
}

/** This rectangle carried along as [from] is stretched onto [to]. */
private fun Rect.mapped(from: Rect, to: Rect): Rect {
    val sx = to.width / from.width
    val sy = to.height / from.height
    return Rect(to.left + (left - from.left) * sx, to.top + (top - from.top) * sy, to.left + (right - from.left) * sx, to.top + (bottom - from.top) * sy)
}

/** Seconds since this entered the composition, renewed every frame. */
@Composable
private fun rememberSeconds(): State<Float> {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { seconds.floatValue = (it - start) / 1e9f }
    }
    return seconds
}
