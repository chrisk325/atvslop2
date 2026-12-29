package dev.orchard.launcher.system

import android.content.Context
import android.content.Intent
import dev.orchard.launcher.MainActivity

enum class HomePress { Single, Double, Long }

/**
 * Tells single, double and long presses of the Home button apart.
 *
 * A single press is reported the moment the button comes up. Waiting to see whether a second one follows would make
 * every press feel slow, and being Home already is the right place for a double press to continue from.
 */
class HomePressClassifier(private val doubleMs: Long = 300, val longMs: Long = 500) {
    private var down = false
    private var downAt = 0L

    /** This press has already been reported; its release means nothing. */
    private var spent = false
    private var lastSingle: Long? = null

    fun down(now: Long): HomePress? {
        if (down) return null
        down = true
        downAt = now
        spent = lastSingle?.let { now - it <= doubleMs } ?: false
        lastSingle = null
        return if (spent) HomePress.Double else null
    }

    /** To be called [longMs] after [down]. */
    fun held(now: Long): HomePress? {
        if (!down || spent || now - downAt < longMs) return null
        spent = true
        return HomePress.Long
    }

    fun up(now: Long): HomePress? {
        if (!down) return null
        down = false
        if (spent) return null
        if (now - downAt >= longMs) return HomePress.Long
        lastSingle = now
        return HomePress.Single
    }

    fun cancel() {
        down = false
        lastSingle = null
    }
}

/** What the Home button asks of the launcher. */
enum class HomeRequest {
    Home, Switcher, ControlCenter;

    companion object {
        private const val EXTRA = "dev.orchard.launcher.REQUEST"

        fun of(intent: Intent): HomeRequest? = intent.getStringExtra(EXTRA)?.let { name -> entries.firstOrNull { it.name == name } }

        /** An intent that brings the launcher to the front, wherever it is, and then does [request]. */
        fun intent(context: Context, request: HomeRequest): Intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA, request.name)
    }
}

fun HomePress.request(): HomeRequest = when (this) {
    HomePress.Single -> HomeRequest.Home
    HomePress.Double -> HomeRequest.Switcher
    HomePress.Long -> HomeRequest.ControlCenter
}

/** Passes Home presses straight to the launcher when it is in front, without the round trip through an intent. */
object HomeRequests {
    /** Set by the launcher's window while it is resumed. Main thread only. */
    var receiver: ((HomeRequest) -> Unit)? = null

    /** Offers the launcher in front a button it may be waiting to learn; true if it was. Main thread only. */
    var learner: ((keyCode: Int) -> Boolean)? = null

    fun deliver(context: Context, request: HomeRequest) {
        receiver?.invoke(request) ?: context.startActivity(HomeRequest.intent(context, request))
    }
}
