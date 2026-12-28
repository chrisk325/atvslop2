package dev.orchard.launcher.ui.shelf

import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.model.ShelfAspect
import dev.orchard.launcher.model.ShelfItem
import kotlin.math.floor

/** Where the Top Shelf's parts sit, in canvas points. */
object ShelfMetrics {
    /** Top edge of the Dock's glass at rest. The shelf's content ends [DockClearance] above it. */
    const val DockTop = 690f
    private const val DockClearance = 40f

    /** How far the shelf travels up, at least, while the grid takes over (`HomeState.depth` 0 -> 1). */
    const val ScrollAway = 420f

    const val SafeX = 80f
    const val SafeWidth = Tv.CanvasWidth - SafeX * 2
    const val CardGap = 40f
    const val CardCorner = 22f
    const val CardScale = 1.1f

    /** Four 16:9 cards fill the safe width exactly, as in the HIG's four-column grid, and the fifth peeks in. */
    private const val WideHeight = 231f

    /** Rows with posters or squares; every card takes the height of the tallest, per the HIG. */
    private const val TallHeight = 300f

    /** From a card's bottom edge to its caption; leaves room for the focused card to grow. */
    const val CaptionGap = 16f
    const val CaptionHeight = 62f

    /** From a card's top edge up to the top of its row's title. */
    const val HeaderRise = 68f

    /** Bottom edge of the cards with the Dock below them, and with the shelf filling the screen. */
    const val RestBottom = DockTop - DockClearance - CaptionHeight - CaptionGap
    const val FullBottom = Tv.CanvasHeight - 60f - CaptionHeight - CaptionGap - 4f

    fun rowHeight(items: List<ShelfItem>): Float = if (items.all { it.aspect == ShelfAspect.Wide }) WideHeight else TallHeight
    fun cardWidth(item: ShelfItem, height: Float): Float = floor(height * item.aspect.ratio)

    /** Size to decode artwork at for a card side of [points], sharp even while focused. */
    fun pixels(points: Float, density: Float): Int = (points * density * CardScale).toInt()

    /** How far below its place the next row waits: just out of sight. */
    fun rowTravel(height: Float): Float = height + HeaderRise + (Tv.CanvasHeight - FullBottom) + 8f
}
