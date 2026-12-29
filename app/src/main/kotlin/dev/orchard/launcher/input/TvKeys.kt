package dev.orchard.launcher.input

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

enum class TvKey {
    Up, Down, Left, Right, Select, Back, Menu, PlayPause,

    /** The button the user picked to open the App Switcher. */
    Switcher,
}

enum class KeyPhase {
    /** The button went down. Directions act here. */
    Press,

    /** A held direction, already throttled to a comfortable rate. */
    Repeat,

    /** Any button that is not a direction, let go before it became a long press: act here. */
    Click,

    /** A button that is not a direction, held for [KeyRouter.LONG_PRESS_MS]. No [Click] follows. */
    LongPress,

    /** The button came up, whatever happened before. Undo pressed visuals here. */
    Release,
}

/** Whatever currently owns the remote. Returns true when the key was used. */
fun interface KeyTarget {
    fun onKey(key: TvKey, phase: KeyPhase): Boolean
}

val TvKey.isDirection: Boolean get() = this == TvKey.Up || this == TvKey.Down || this == TvKey.Left || this == TvKey.Right

/** True for the phases in which a direction moves focus. */
fun isMove(key: TvKey, phase: KeyPhase): Boolean = key.isDirection && (phase == KeyPhase.Press || phase == KeyPhase.Repeat)

/** Remote buttons that can be given a job of the user's choice. */
object SpareButtons {
    const val NONE = KeyEvent.KEYCODE_UNKNOWN

    /** Without these the launcher, or the TV, could no longer be used. */
    private val taken = setOf(
        KeyEvent.KEYCODE_UNKNOWN, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_TV_POWER,
        KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
    )

    fun isSpare(code: Int) = code !in taken

    private val names = mapOf(
        KeyEvent.KEYCODE_PROG_RED to "Red", KeyEvent.KEYCODE_PROG_GREEN to "Green", KeyEvent.KEYCODE_PROG_YELLOW to "Yellow",
        KeyEvent.KEYCODE_PROG_BLUE to "Blue", KeyEvent.KEYCODE_VOLUME_MUTE to "Mute", KeyEvent.KEYCODE_TV_INPUT to "Input",
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "Play/Pause", KeyEvent.KEYCODE_ASSIST to "Assistant", KeyEvent.KEYCODE_VOICE_ASSIST to "Assistant",
    )

    /** "Red", "Channel Up", "Button 3". */
    fun nameOf(code: Int): String = names[code] ?: KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").let { raw ->
        if (raw.all(Char::isDigit)) "Button $raw" else raw.split('_').joinToString(" ") { it.lowercase().replaceFirstChar(Char::uppercase) }
    }
}

/**
 * Turns raw remote [KeyEvent]s into [TvKey] phases: long press, and evenly paced repeats that speed up while held.
 * [switcherButton] is the key code that opens the App Switcher, or [SpareButtons.NONE]; it wins over the button's usual job.
 */
class KeyRouter(private val target: KeyTarget, private val switcherButton: () -> Int = { SpareButtons.NONE }) {
    private val handler = Handler(Looper.getMainLooper())
    private var down: TvKey? = null
    private var longPressed = false
    private var lastMove = 0L
    private var repeats = 0

    private val longPress = Runnable {
        val key = down ?: return@Runnable
        longPressed = true
        target.onKey(key, KeyPhase.LongPress)
    }

    fun dispatch(event: KeyEvent): Boolean {
        val chosen = event.keyCode != SpareButtons.NONE && event.keyCode == switcherButton()
        val key = if (chosen) TvKey.Switcher else map(event.keyCode) ?: return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) press(key) else repeat(key)
            KeyEvent.ACTION_UP -> release(key)
        }
        return true
    }

    /** Forget a held button, e.g. because another window took over before it came up. */
    fun cancel() {
        handler.removeCallbacks(longPress)
        down?.let { target.onKey(it, KeyPhase.Release) }
        down = null
    }

    private fun press(key: TvKey) {
        handler.removeCallbacks(longPress)
        down = key
        longPressed = false
        repeats = 0
        lastMove = SystemClock.uptimeMillis()
        target.onKey(key, KeyPhase.Press)
        if (!key.isDirection) handler.postDelayed(longPress, LONG_PRESS_MS)
    }

    private fun repeat(key: TvKey) {
        if (down != key || !key.isDirection) return
        val now = SystemClock.uptimeMillis()
        val interval = if (repeats < 4) SLOW_REPEAT_MS else FAST_REPEAT_MS
        if (now - lastMove < interval) return
        lastMove = now
        repeats++
        target.onKey(key, KeyPhase.Repeat)
    }

    private fun release(key: TvKey) {
        // A key-up whose key-down went to another window is not a click here.
        if (down != key) return
        handler.removeCallbacks(longPress)
        down = null
        if (!longPressed && !key.isDirection) target.onKey(key, KeyPhase.Click)
        target.onKey(key, KeyPhase.Release)
    }

    private fun map(code: Int): TvKey? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> TvKey.Up
        KeyEvent.KEYCODE_DPAD_DOWN -> TvKey.Down
        KeyEvent.KEYCODE_DPAD_LEFT -> TvKey.Left
        KeyEvent.KEYCODE_DPAD_RIGHT -> TvKey.Right
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> TvKey.Select
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> TvKey.Back
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> TvKey.Menu
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_BUTTON_X -> TvKey.PlayPause
        else -> null
    }

    companion object {
        const val LONG_PRESS_MS = 480L
        private const val SLOW_REPEAT_MS = 130L
        private const val FAST_REPEAT_MS = 85L
    }
}
