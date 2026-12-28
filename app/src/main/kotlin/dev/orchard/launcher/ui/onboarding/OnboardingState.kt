package dev.orchard.launcher.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.UiSound
import kotlinx.coroutines.launch

enum class OnboardingStep(val title: String, val text: String) {
    Welcome("Welcome to Orchard", "A calm new Home Screen for your TV."),
    Titles(
        "Pick Up Where You Left Off",
        "Highlight an app to see what you were watching in it. Android asks first, because this is private to your TV.",
    ),
    Home(
        "Make Orchard Your Home Screen",
        "See it when your TV turns on, and whenever you press the Home button.",
    ),
    Shortcuts("A Few Shortcuts", "You can find these again in Settings, under Remotes and Buttons."),
}

enum class OnboardingAction { Next, Finish, AllowTitles, SetAsDefault, HomeButton }

@Immutable
data class Choice(val label: String, val action: OnboardingAction)

/** What a step offers. There is always a way on that asks for nothing. */
fun OnboardingStep.choices(titlesAllowed: Boolean, isHome: Boolean): List<Choice> = when (this) {
    OnboardingStep.Welcome -> listOf(Choice("Get Started", OnboardingAction.Next), Choice("Set Up Later", OnboardingAction.Finish))
    OnboardingStep.Titles ->
        if (titlesAllowed) listOf(Choice("Continue", OnboardingAction.Next))
        else listOf(Choice("Allow Access", OnboardingAction.AllowTitles), Choice("Not Now", OnboardingAction.Next))
    OnboardingStep.Home ->
        if (isHome) listOf(Choice("Continue", OnboardingAction.Next))
        else listOf(
            Choice("Set as Default", OnboardingAction.SetAsDefault),
            Choice("Take Over the Home Button", OnboardingAction.HomeButton),
            Choice("Not Now", OnboardingAction.Next),
        )
    OnboardingStep.Shortcuts -> listOf(Choice("Start Using Orchard", OnboardingAction.Finish))
}

/** First run: a few pages side by side, one visible at a time. */
@Stable
class OnboardingState(val launcher: LauncherState, val entry: OverlayEntry) : KeyTarget {
    private val system = launcher.services.system
    var titlesAllowed by mutableStateOf(launcher.services.shelf.hasAccess.value)
        private set

    /** The Home button leads here, one way or the other. */
    var isHome by mutableStateOf(leadsHome())
        private set

    /** Leaves out what has been settled already, for instance from a computer. */
    val steps = OnboardingStep.entries.filterNot { it == OnboardingStep.Titles && titlesAllowed || it == OnboardingStep.Home && isHome }

    private var index by mutableIntStateOf(0)
    val step: OnboardingStep get() = steps[index]

    /** Which page is in the middle of the screen; fractions while sliding. */
    val position = Animatable(0f)

    var focus by mutableIntStateOf(0)
        private set
    var pressed by mutableStateOf(false)
        private set

    /** The user was sent to one of Android's screens from this step. */
    private var asked: OnboardingStep? = null

    val choices: List<Choice> get() = step.choices(titlesAllowed, isHome)

    suspend fun followAccess(): Nothing = launcher.services.shelf.hasAccess.collect {
        titlesAllowed = it
        advanceIfDone()
    }

    private fun leadsHome() = system.isDefaultLauncher() || system.isHomeServiceEnabled()

    /** Back from one of Android's screens: move on if the user did what they went for. */
    fun recheck() {
        isHome = leadsHome()
        advanceIfDone()
    }

    private fun advanceIfDone() {
        val done = asked == step && (step == OnboardingStep.Titles && titlesAllowed || step == OnboardingStep.Home && isHome)
        if (done) go(1) else focus = focus.coerceAtMost(choices.lastIndex)
    }

    private fun go(by: Int) {
        val to = index + by
        if (to !in steps.indices) return
        index = to
        asked = null
        focus = 0
        launcher.scope.launch { position.animateTo(to.toFloat(), Motion.scroll()) }
    }

    fun perform(action: OnboardingAction) {
        when (action) {
            OnboardingAction.Next -> go(1)
            OnboardingAction.Finish -> {
                launcher.services.settings.update { it.copy(onboardingDone = true) }
                launcher.close(entry)
            }
            OnboardingAction.AllowTitles -> {
                asked = step
                system.requestTvListingsPermission()
            }
            OnboardingAction.SetAsDefault -> {
                asked = step
                system.requestDefaultLauncher()
            }
            OnboardingAction.HomeButton -> {
                asked = step
                system.openAccessibilitySettings()
            }
        }
    }

    override fun onKey(key: TvKey, phase: KeyPhase): Boolean {
        if (phase == KeyPhase.Release) pressed = false
        return when {
            isMove(key, phase) -> {
                val to = focus + when (key) { TvKey.Up -> -1; TvKey.Down -> 1; else -> return false }
                if (to !in choices.indices) return false
                focus = to
                pressed = false
                true
            }
            key == TvKey.Select -> {
                if (phase == KeyPhase.Press) pressed = true
                if (phase == KeyPhase.Click) {
                    system.playSound(UiSound.Select)
                    choices.getOrNull(focus)?.let { perform(it.action) }
                }
                true
            }
            key == TvKey.Back -> {
                if (phase == KeyPhase.Click) go(-1)
                true
            }
            else -> true
        }
    }
}
