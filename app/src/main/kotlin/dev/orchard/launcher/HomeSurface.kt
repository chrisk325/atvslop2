package dev.orchard.launcher

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import dev.orchard.launcher.input.KeyTarget

/** What menus, folders, the switcher and Settings need from the home screen below them, whichever one it is. */
interface HomeSurface : KeyTarget {
    /** At the place Back leads to, so that Back twice can mean something else. */
    val atRest: Boolean

    fun returnToTop()

    /** Where the tile [key] is on the canvas, in px at focus scale 1, or null when out of sight. */
    fun rectOf(key: String): Rect?

    /** How far a tile is pressed in, 0..1. */
    fun pressOf(key: String): Float

    /** Moves focus to a tile, after an overlay changed the layout. */
    fun focus(key: String)

    /** Icons start to wobble and the tile [key] is picked up. */
    fun beginEditing(key: String)

    /** The artwork on the focused card of the title [itemId], with its corners painted in. */
    fun cardOf(itemId: String): ImageBitmap?
}
