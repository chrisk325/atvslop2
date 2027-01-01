package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

/** An installed app, with its icon already baked for the GPU. [id] is the flattened launcher component. */
@Immutable
class AppInfo(
    val id: String,
    val packageName: String,
    val label: String,
    val art: TileArt,
    val removable: Boolean,
    val installedAt: Long = 0L,
)

/**
 * A 5:3 tvOS-style icon. [tile] has its continuous corners and edge light baked in, so drawing it needs no clip.
 * [accent] / [accentDeep] are colours taken from it, used for the launch splash and for apps that publish no artwork.
 */
@Immutable
class TileArt(
    val tile: ImageBitmap,
    val accent: Color,
    val accentDeep: Color,
    /** The same picture as a 16:9 card with tighter corners, for Prism. */
    val plate: ImageBitmap = tile,
    /** The app's icon proper, small and square, without round corners: [plate]'s companion for lists and captions. */
    val square: ImageBitmap = tile,
)

/** What an app shows in the Top Shelf while it is highlighted in the Dock. */
@Immutable
data class ShelfContent(val packageName: String, val rows: List<ShelfRow>) {
    val isEmpty: Boolean get() = rows.all { it.items.isEmpty() }
}

@Immutable
data class ShelfRow(val id: String, val title: String, val kind: ShelfRowKind, val items: List<ShelfItem>)

enum class ShelfRowKind { ContinueWatching, Channel }

enum class ShelfAspect(val ratio: Float) { Wide(16f / 9f), Poster(2f / 3f), Square(1f) }

@Immutable
data class ShelfItem(
    val id: String,
    val packageName: String,
    val title: String,
    /** e.g. "S2 E4 · The Crossing". */
    val subtitle: String? = null,
    val description: String? = null,
    /** e.g. "Drama · 2024 · 48 min". */
    val metadata: String? = null,
    val artUri: String? = null,
    val aspect: ShelfAspect = ShelfAspect.Wide,
    /** Watched fraction 0..1, or null when there is nothing to resume. */
    val progress: Float? = null,
    /** e.g. "23 min left". */
    val remaining: String? = null,
    val isLive: Boolean = false,
    /** Deep link that plays or opens the title in its app. */
    val intentUri: String? = null,
    /** When it was last watched, as far as its app says; 0 if it does not. Orders titles of different apps. */
    val watchedAt: Long = 0L,
)

/** Full-screen artwork: a sharp image plus a small pre-blurred copy that all glass on top of it samples. */
@Immutable
class SceneArt(
    val key: String,
    val sharp: ImageBitmap,
    val blurred: ImageBitmap,
    val accent: Color,
    /** What takes the place of [sharp] when the grid scrolls in. */
    val behindApps: ImageBitmap = blurred,
    /** Only a little out of focus: enough for icons to stand out, and the picture is still there. For Prism's page of apps. */
    val light: ImageBitmap = blurred,
)

@Immutable
class RecentApp(val appId: String, val lastUsed: Long)

@Immutable
data class NowPlaying(
    val packageName: String,
    val title: String,
    val artist: String?,
    val artwork: ImageBitmap?,
    val isPlaying: Boolean,
)
