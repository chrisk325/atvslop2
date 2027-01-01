package dev.orchard.launcher.ui.prism

import dev.orchard.launcher.design.Tv

/** Where Prism's parts sit, in canvas points with the page at the top. */
internal object PrismMetrics {
    const val EDGE = 72f
    const val VIEW = Tv.CanvasWidth - 2 * EDGE

    const val BAR_TOP = 26f
    const val BAR_HEIGHT = 72f

    /** The strip of apps: how wide they are, and the one with focus. All hang from the same line. */
    const val STRIP_TOP = 130f
    const val STRIP_ICON = 200f
    const val STRIP_FOCUSED = 336f

    /** How much a focused icon grows on the page with all apps and in folders. */
    const val ICON_SCALE = 1.1f

    const val CARD_HEIGHT = 225f
    const val CARD_GAP = 32f
    const val CARD_CORNER = 16f
    const val CARD_SCALE = 1.06f

    /** Top of the first row's title; its cards follow [HEADER] below, its captions below those. */
    const val FEED_TOP = 792f
    const val HEADER = 60f
    const val CAPTION_GAP = 18f
    const val CAPTION = 66f
    const val ROW_PITCH = HEADER + CARD_HEIGHT + CAPTION_GAP + CAPTION + 46f

    /** Where the title of the focused row comes to rest. */
    const val FOCUS_TOP = 640f

    /** Bottom edges of what is said about the focused app, with a feed below it and without, and about the focused title. */
    const val HERO_BOTTOM = FEED_TOP - 34f
    const val HERO_BOTTOM_ALONE = 960f
    const val TITLE_BOTTOM = FOCUS_TOP - 30f

    fun rowTop(slot: Float) = FEED_TOP + slot * ROW_PITCH
    fun scrollFor(row: Int) = rowTop(row.toFloat()) - FOCUS_TOP
}
