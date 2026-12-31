package dev.orchard.launcher.ui.onboarding

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orchard.launcher.LauncherState
import dev.orchard.launcher.OverlayEntry
import dev.orchard.launcher.design.Motion
import dev.orchard.launcher.design.Moving
import dev.orchard.launcher.input.KeyPhase
import dev.orchard.launcher.input.KeyTarget
import dev.orchard.launcher.input.TvKey
import dev.orchard.launcher.input.isMove
import dev.orchard.launcher.model.OptimizerState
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
    Speed(
        "Make Orchard Faster",
        "This installs Orchard again, compiled for your TV. Your settings stay.\n" +
            "Allow it if Android asks. The screen then goes dark for a minute or two.",
    ),
    Shortcuts("A Few Shortcuts", "You can find these again in Settings, under Remotes and Buttons."),
}

enum class OnboardingAction { Next, Finish, AllowTitles, SetAsDefault, HomeButton, Optimize, Close }

@Immutable
data class Choice(val label: String, val action: OnboardingAction)

/** What a step offers. There is always a way on that asks for nothing. */
fun OnboardingStep.choices(titlesAllowed: Boolean, isHome: Boolean, working: Boolean = false): List<Choice> = when (this) {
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
    OnboardingStep.Speed ->
        if (working) listOf(Choice("Screen goes dark for a minute…", OnboardingAction.Optimize))
        else listOf(Choice("Optimize Now", OnboardingAction.Optimize), Choice("Not Now", OnboardingAction.Close))
    OnboardingStep.Shortcuts -> listOf(Choice("Start Using Orchard", OnboardingAction.Finish))
}

/** First run: a few pages side by side, one visible at a time. */
@Stable
class OnboardingState(val launcher: LauncherState, val entry: OverlayEntry, only: List<OnboardingStep>? = null) : KeyTarget {
    private val system = launcher.services.system
    var titlesAllowed by mutableStateOf(launcher.services.shelf.hasAccess.value)
        private set

    /** The Home button leads here, one way or the other. */
    var isHome by mutableStateOf(leadsHome())
        private set

    /** Leaves out what has been settled already, for instance from a computer. */
    val steps = only ?: OnboardingStep.entries.filterNot { it == OnboardingStep.Speed || it == OnboardingStep.Titles && titlesAllowed || it == OnboardingStep.Home && isHome }

    private var index by mutableIntStateOf(0)
    val step: OnboardingStep get() = steps[index]

    /** Which page is in the middle of the screen; fractions while sliding. */
    val position = Moving(0f)

    var focus by mutableIntStateOf(0)
        private set
    var pressed by mutableStateOf(false)
        private set

    /** The user was sent to one of Android's screens from this step. */
    private var asked: OnboardingStep? = null

    /** The launcher is being packed up to be installed again. */
    var working by mutableStateOf(false)
        private set

    val choices: List<Choice> get() = step.choices(titlesAllowed, isHome, working)

    suspend fun followOptimizer(): Nothing = launcher.services.optimizer.state.collect {
        val before = working
        working = it == OptimizerState.Working
        focus = focus.coerceAtMost(choices.lastIndex)
        // Called off or refused; Settings says what can be done about it.
        if (before && !working) launcher.close(entry)
    }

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
            OnboardingAction.Optimize -> launcher.services.optimizer.start()
            OnboardingAction.Close -> launcher.close(entry)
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
                if (phase == KeyPhase.Click) if (step == OnboardingStep.Speed) launcher.close(entry) else go(-1)
                true
            }
            else -> true
        }
    }
}
