package dev.orchard.launcher.design

import androidx.compose.animation.core.CubicBezierEasing

/**
 * One motion vocabulary for the whole launcher, so every surface moves the way tvOS does:
 * focus arrives quickly with a hint of overshoot, focus leaves slower and without any, and large surfaces travel on
 * critically damped springs that can be interrupted at any moment without a velocity jump.
 */
object Motion {
    /**
     * A spring usually counts as over within 0.01 of its target. For a progress from 0 to 1 that carries something across
     * the screen this is a jump of 20 pixels in the last frame, so here it runs on until there is nothing to see.
     */
    private const val FINE = 0.0005f
    private val Soft = CubicBezierEasing(0.33f, 0f, 0.3f, 1f)
    private val FocusIn = Movement.Spring(0.74f, 420f, FINE)
    private val FocusOut = Movement.Spring(1f, 190f, FINE)
    private val Press = Movement.Spring(0.9f, 1100f, FINE)
    private val Release = Movement.Spring(0.55f, 520f, FINE)
    private val Scroll = Movement.Spring(1f, 150f, FINE)
    private val Reflow = Movement.Spring(0.82f, 260f, FINE)
    private val PanelIn = Movement.Spring(0.8f, 300f, FINE)
    private val PanelOut = Movement.Spring(1f, 480f, FINE)
    private val Tilt = Movement.Spring(0.5f, 170f, FINE)
    private val Launch = Movement.Spring(1f, 130f, FINE)
    private val Page = Movement.Spring(1f, 150f, threshold = 0.1f)
    private val FastPage = Movement.Spring(1f, 480f, threshold = 0.1f)
    private val Glide = Movement.Spring(0.86f, 240f, FINE)
    private val Lead = Movement.Spring(0.8f, 400f, FINE)
    private val Trail = Movement.Spring(0.96f, 360f, FINE)
    private val Pop = Movement.Spring(0.56f, 330f, FINE)
    private val Jelly = Movement.Spring(0.44f, 250f, FINE)
    private val Sheet = Movement.Spring(0.92f, 150f, FINE)
    private val Dissolve = Movement.Timed(480, Soft)

    /** An element gaining focus. */
    fun focusIn(): Movement = FocusIn

    /** An element losing focus: longer than [focusIn], as in UIKit's focus coordinator. */
    fun focusOut(): Movement = FocusOut

    /** The remote's click travelling down into an element. */
    fun press(): Movement = Press
    fun release(): Movement = Release

    /** Scrolling a page, or moving the dock and shelf. */
    fun scroll(): Movement = Scroll

    /** [scroll] and its faster sibling for something measured in points, where a tenth is nothing to see. */
    fun page(): Movement = Page
    fun fastPage(): Movement = FastPage

    /** Icons flowing out of the way while one is being moved. */
    fun reflow(): Movement = Reflow

    /** Panels: context menu, folder, Control Center. */
    fun panelIn(): Movement = PanelIn
    fun panelOut(): Movement = PanelOut

    /** An icon tilting towards the direction focus came from, then settling. */
    fun tilt(): Movement = Tilt

    /** An app opening out of its icon, and closing back into it. */
    fun launch(): Movement = Launch

    /** Prism: the Dock's magnifier and the top bar's pill following focus. */
    fun glide(): Movement = Glide

    /** Prism: the front and the back of a highlight that flows from one option to the next. */
    fun lead(): Movement = Lead
    fun trail(): Movement = Trail

    /** Prism: menus and panels springing out of what was pressed, a little further than they need to. */
    fun pop(): Movement = Pop

    /** Goes with [pop] across the other axis; slower to settle, so a pane wobbles like jelly. */
    fun jelly(): Movement = Jelly

    /** Prism: the sheet with all apps. */
    fun sheet(): Movement = Sheet

    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val EaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

    /** Full-screen artwork dissolves. */
    fun dissolve(): Movement = Dissolve
    fun fade(millis: Int = 220): Movement = Movement.Timed(millis, Soft)
}
