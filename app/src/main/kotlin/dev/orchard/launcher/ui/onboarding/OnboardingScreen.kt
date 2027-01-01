package dev.orchard.launcher.ui.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.design.GlassSource
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Movement
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.design.Tv
import dev.orchard.launcher.design.TvColors
import dev.orchard.launcher.design.TvText
import dev.orchard.launcher.design.TvType
import dev.orchard.launcher.design.canvasSize
import dev.orchard.launcher.design.drawBlurred
import dev.orchard.launcher.design.glass
import dev.orchard.launcher.model.SceneArt
import dev.orchard.launcher.ui.settings.Art
import dev.orchard.launcher.ui.settings.ArtView
import dev.orchard.launcher.ui.settings.Gesture
import dev.orchard.launcher.ui.settings.Glyph
import dev.orchard.launcher.ui.settings.PlateColor
import dev.orchard.launcher.ui.settings.RemoteButton
import dev.orchard.launcher.ui.settings.drawFocusPlate
import dev.orchard.launcher.ui.settings.drawPicture
import dev.orchard.launcher.ui.settings.softShadow
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.delay

/** How far apart neighbouring pages are, in canvas points. */
private const val PAGE = 1500f

/** Out-of-focus wallpapers, one per step, dissolving into each other as the pages slide. */
@Stable
private class Backdrop(private val position: Moving) : GlassSource {
    val scenes = mutableStateListOf<SceneArt>()
    val reveal = Moving(0f)

    override fun DrawScope.drawScene() {
        drawRect(Night, size = canvasSize())
        if (scenes.isEmpty()) return
        val at = position.value.coerceAtLeast(0f)
        val under = floor(at).toInt()
        drawBlurred(scenes[under % scenes.size].blurred, reveal.value)
        val over = at - under
        if (over > 0f) drawBlurred(scenes[(under + 1) % scenes.size].blurred, over * reveal.value)
        // Keeps white text readable on any wallpaper.
        drawRect(Color.Black, size = canvasSize(), alpha = 0.36f)
    }

    private companion object {
        val Night = Brush.verticalGradient(listOf(Color(0xFF2A2440), Color(0xFF0D0C14)))
    }
}

@Composable
fun OnboardingScreen(state: OnboardingState) {
    val launcher = state.launcher
    val presence = state.entry.presence
    val backdrop = remember { Backdrop(state.position) }
    LaunchedEffect(launcher.resumed) { if (launcher.resumed) state.recheck() }
    LaunchedEffect(state) { state.followAccess() }
    LaunchedEffect(state) { state.followOptimizer() }
    LaunchedEffect(Unit) {
        val artwork = launcher.services.artwork
        artwork.wallpapers.take(state.steps.size).forEach { wallpaper ->
            backdrop.scenes += artwork.wallpaper(wallpaper.id)
            if (backdrop.scenes.size == 1) backdrop.reveal.animateTo(1f, Motion.dissolve())
        }
    }
    val near by remember { derivedStateOf { floor(state.position.value).toInt()..ceil(state.position.value).toInt() } }

    // Nothing may show through while it opens; when it closes, it flies past the viewer and Home is behind it.
    fun gone() = if (state.entry.closing) 1f - presence.value.coerceIn(0f, 1f) else 0f

    Box(Modifier.fillMaxSize().graphicsLayer {
        val s = 1f + 0.35f * gone()
        scaleX = s
        scaleY = s
        transformOrigin = TransformOrigin.Center
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = 1f - gone()
    }) {
        Spacer(Modifier.fillMaxSize().drawBehind {
            with(backdrop) { drawScene() }
            drawRect(Color.Black, alpha = 0.22f)
        })
        state.steps.forEachIndexed { i, step ->
            if (i in near) key(step) { StepView(state, step, i, backdrop) }
        }
        if (state.steps.size > 1) Spacer(Modifier.offset(y = 1000.dp).size(Tv.CanvasWidth.dp, 12.dp).drawBehind { drawDots(state.position.value, state.steps.size) })
    }
}

/** The current page's dot is a pill; the length moves over to its neighbour with the page. */
private fun DrawScope.drawDots(position: Float, count: Int) {
    val dot = 12.dp.toPx()
    val gap = 14.dp.toPx()
    val extra = 26.dp.toPx()
    var x = (size.width - (dot + gap) * count + gap - extra) / 2
    for (i in 0 until count) {
        val here = (1f - abs(position - i)).coerceIn(0f, 1f)
        val width = dot + extra * here
        drawRoundRect(Color.White, Offset(x, 0f), Size(width, dot), CornerRadius(dot / 2), alpha = 0.35f + 0.65f * here)
        x += width + gap
    }
}

private class Card(val x: Float, val y: Float, val width: Float, val height: Float)

private val SmallCard = Card(620f, 700f, 680f, 210f)
private val LargeCard = Card(270f, 400f, 1380f, 500f)

private const val CHOICE_HEIGHT = 70f
private const val CHOICE_PITCH = 84f

@Composable
private fun StepView(state: OnboardingState, step: OnboardingStep, index: Int, backdrop: Backdrop) {
    val launcher = state.launcher
    val density = LocalDensity.current.density
    val card = if (step == OnboardingStep.Welcome) SmallCard else LargeCard
    val current = state.step == step
    fun away() = index - state.position.value

    Box(Modifier.fillMaxSize().graphicsLayer {
        translationX = away() * PAGE * density
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = (1f - (abs(away()) - 0.08f) / 0.6f).coerceIn(0f, 1f)
    }) {
        val titleY = if (step == OnboardingStep.Welcome) if (state.entry.prism) 400f else {
            Hello(Modifier.offset(560.dp, 130.dp).size(800.dp, (800f * HELLO_HEIGHT / HELLO_WIDTH).dp))
            500f
        } else 128f
        val wide = Modifier.width(1280.dp)
        TvText(step.title, TvType.Title1, wide.offset(320.dp, titleY.dp), align = TextAlign.Center)
        TvText(
            step.text, Lead, wide.offset(320.dp, (titleY + 108f).dp), color = { TvColors.SecondaryLabel }, maxLines = 2, align = TextAlign.Center,
        )
        Box(
            Modifier.offset(card.x.dp, card.y.dp).size(card.width.dp, card.height.dp)
                .glass(56.dp, origin = { Offset(card.x + away() * PAGE, card.y) * density }, source = backdrop)
        )
        val choicesX = if (step == OnboardingStep.Welcome) card.x + 50f else card.x + card.width - 50f - 580f
        when (step) {
            OnboardingStep.Welcome -> Unit
            OnboardingStep.Titles -> WatchingSample(backdrop.scenes)
            OnboardingStep.Home -> ArtView(
                Art.Home(launcher.settings.columns), launcher,
                Modifier.offset(270.dp, 400.dp).size(740.dp, 500.dp).graphicsLayer { scaleX = 0.9f; scaleY = 0.9f; compositingStrategy = CompositingStrategy.ModulateAlpha },
            )
            OnboardingStep.Speed -> ArtView(
                Art.Plate(Glyph.Bolt, PlateColor.Orange), launcher,
                Modifier.offset(270.dp, 400.dp).size(740.dp, 500.dp).graphicsLayer { scaleX = 0.9f; scaleY = 0.9f; compositingStrategy = CompositingStrategy.ModulateAlpha },
            )
            OnboardingStep.Shortcuts -> Shortcuts(launcher)
        }

        val choices = step.choices(state.titlesAllowed, state.isHome, state.working)
        val width = 580f
        val height = choices.size * CHOICE_PITCH - (CHOICE_PITCH - CHOICE_HEIGHT)
        val top = if (step == OnboardingStep.Shortcuts) card.y + card.height - 46f - height else card.y + (card.height - height) / 2
        choices.forEachIndexed { i, choice ->
            key(choice.label) {
                val focused = current && i == state.focus
                ChoiceView(
                    choice.label, focused, focused && state.pressed,
                    Modifier.zIndex(if (focused) 1f else 0f).offset(choicesX.dp, (top + i * CHOICE_PITCH).dp).size(width.dp, CHOICE_HEIGHT.dp),
                )
            }
        }
    }
}

private val Lead = TvType.Callout.copy(lineBreak = LineBreak.Heading)

@Composable
private fun ChoiceView(label: String, focused: Boolean, pressed: Boolean, modifier: Modifier) {
    val focus = remember { Moving(0f) }
    val press = remember { Moving(0f) }
    LaunchedEffect(focused) { focus.animateTo(if (focused) 1f else 0f, if (focused) Motion.focusIn() else Motion.focusOut()) }
    LaunchedEffect(pressed) { press.animateTo(if (pressed) 1f else 0f, if (pressed) Motion.press() else Motion.release()) }
    val color = remember { ColorProducer { lerp(TvColors.Label, TvColors.OnFocus, focus.value.coerceIn(0f, 1f)) } }
    Box(
        modifier
            .graphicsLayer {
                val s = 1f + 0.045f * focus.value - 0.03f * press.value
                scaleX = s
                scaleY = s
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind { drawFocusPlate(focus.value.coerceIn(0f, 1f), press.value, corner = size.height / 2) }
            .clearAndSetSemantics {
                contentDescription = label
                selected = focused
            },
        contentAlignment = Alignment.Center,
    ) { TvText(label, TvType.Callout, color = color) }
}

/** What Continue Watching will look like: three stills with how far you got. */
@Composable
private fun WatchingSample(scenes: List<SceneArt>) {
    val cards = listOf(Card(318f, 470f, 300f, 169f), Card(648f, 470f, 300f, 169f), Card(318f, 672f, 300f, 169f), Card(648f, 672f, 300f, 169f))
    val watched = listOf(0.62f, 0.28f, 0.85f, 0.41f)
    val shown = remember { Moving(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, Movement.Timed(900, Motion.EaseOut, delayMillis = 300)) }
    cards.forEachIndexed { i, card ->
        val scene = scenes.getOrNull(i) ?: return@forEachIndexed
        Spacer(
            Modifier.offset(card.x.dp, card.y.dp).size(card.width.dp, card.height.dp).softShadow(20.dp, alpha = 0.35f, drop = 10.dp)
                .drawPicture(scene.sharp, 20.dp)
                .drawBehind {
                    val line = 7.dp.toPx()
                    val inset = 18.dp.toPx()
                    val length = size.width - inset * 2
                    val at = Offset(inset, size.height - inset - line)
                    drawRoundRect(Color.White, at, Size(length, line), CornerRadius(line), alpha = 0.35f)
                    drawRoundRect(Color.White, at, Size((length * watched[i] * shown.value).coerceAtLeast(line), line), CornerRadius(line))
                }
        )
    }
}

private class Shortcut(val title: String, val how: String, val button: RemoteButton, val gesture: Gesture)

private val shortcuts = listOf(
    Shortcut("App Menu", "Hold Select on an app", RemoteButton.Select, Gesture.Hold),
    Shortcut("Control Center", "Hold Back", RemoteButton.Back, Gesture.Hold),
    Shortcut("App Switcher", "Press Back twice", RemoteButton.Back, Gesture.DoublePress),
    Shortcut("Back to Top", "Press Home", RemoteButton.Home, Gesture.Press),
)

/** The remote shows each shortcut in turn while its line lights up. */
@Composable
private fun Shortcuts(launcher: LauncherState) {
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(launcher.resumed) {
        while (launcher.resumed) {
            delay(3_000)
            shown = (shown + 1) % shortcuts.size
        }
    }
    val tip = shortcuts[shown]
    ArtView(
        Art.Remote(tip.button, tip.gesture), launcher,
        Modifier.offset(270.dp, 400.dp).size(740.dp, 500.dp).graphicsLayer { scaleX = 0.88f; scaleY = 0.88f; compositingStrategy = CompositingStrategy.ModulateAlpha },
    )
    shortcuts.forEachIndexed { i, shortcut ->
        val lit = remember { Moving(if (i == 0) 1f else 0f) }
        LaunchedEffect(i == shown) { lit.animateTo(if (i == shown) 1f else 0f, Motion.fade(300)) }
        Box(Modifier.offset(1020.dp, (436f + i * 76f).dp).size(580.dp, 70.dp).graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = 0.72f + 0.28f * lit.value
        }) {
            TvText(shortcut.title, TvType.Callout, Modifier.align(Alignment.CenterStart).offset(28.dp))
            TvText(shortcut.how, TvType.Body, Modifier.align(Alignment.CenterEnd).offset((-28).dp), color = { TvColors.SecondaryLabel })
        }
    }
}
