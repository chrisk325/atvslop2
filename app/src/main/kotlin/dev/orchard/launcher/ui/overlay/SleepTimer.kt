package dev.orchard.launcher.ui.overlay

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Puts the TV to sleep after a while. Lives with the launcher, so it runs on under other apps. */
@Stable
class SleepTimer(private val scope: CoroutineScope, private val sleep: () -> Unit) {
    /** The chosen length, or 0 when off. */
    var minutes by mutableIntStateOf(0)
        private set

    /** Minutes to go, rounded up. */
    var left by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    fun set(minutes: Int) {
        job?.cancel()
        this.minutes = minutes
        left = minutes
        if (minutes == 0) return
        job = scope.launch {
            while (left > 0) {
                delay(60_000)
                left--
            }
            this@SleepTimer.minutes = 0
            sleep()
        }
    }

    companion object {
        val Choices = listOf(0, 15, 30, 45, 60, 90)
    }
}
