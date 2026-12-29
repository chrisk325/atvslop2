package dev.orchard.launcher

import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.AndroidUiDispatcher
import dev.orchard.launcher.design.WindowGrabber
import dev.orchard.launcher.input.KeyRouter
import dev.orchard.launcher.input.SpareButtons
import dev.orchard.launcher.system.HomeRequest
import dev.orchard.launcher.system.HomeRequests
import dev.orchard.launcher.system.PerformanceGovernor
import dev.orchard.launcher.system.requestSmoothestMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {
    internal lateinit var launcher: LauncherState
        private set
    private lateinit var keys: KeyRouter
    private lateinit var governor: PerformanceGovernor

    /** Another app has been in front since the last resume. */
    private var wasAway = false

    /** Main thread plus Compose's frame clock, which animations started outside composition need. */
    private val uiScope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as OrchardApp
        app.attach(this)
        launcher = LauncherState(app.services, uiScope)
        keys = KeyRouter(launcher) { launcher.settings.switcherButton }
        governor = app.governor
        window.setFormat(PixelFormat.OPAQUE)
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        requestSmoothestMode(window)
        val grabber = WindowGrabber(window)
        setContent { LauncherRoot(launcher, grabber, governor.tier(launcher.settings.glass)) }
        if (savedInstanceState == null) HomeRequest.of(intent)?.let(::handle)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val request = HomeRequest.of(intent) ?: HomeRequest.Home.takeIf { intent.hasCategory(Intent.CATEGORY_HOME) } ?: return
        // Android pauses a window before handing it an intent, so `resumed` is false here even when the user was looking at us.
        if (request != HomeRequest.Home || !wasAway) handle(request)
    }

    private fun handle(request: HomeRequest) {
        val overlay = when (request) {
            HomeRequest.Home -> return launcher.onHomePressed()
            HomeRequest.Switcher -> Overlay.Switcher
            HomeRequest.ControlCenter -> Overlay.ControlCenter
        }
        val top = launcher.topOverlay?.overlay
        if (top == overlay || top == Overlay.Onboarding) return
        launcher.closeAll()
        launcher.open(overlay)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val learner = launcher.buttonLearner
        if (learner != null && SpareButtons.isSpare(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) learner(event.keyCode)
            return true
        }
        return if (!launcher.textInputActive && keys.dispatch(event)) true else super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        wasAway = false
        launcher.onResume()
        governor.watch(window)
        HomeRequests.receiver = ::handle
        HomeRequests.learner = { code -> launcher.buttonLearner?.let { it(code); true } ?: false }
    }

    override fun onPause() {
        HomeRequests.receiver = null
        HomeRequests.learner = null
        governor.unwatch()
        keys.cancel()
        launcher.onPause()
        super.onPause()
    }

    override fun onStop() {
        wasAway = true
        super.onStop()
    }

    override fun onDestroy() {
        uiScope.cancel()
        (application as OrchardApp).detach(this)
        super.onDestroy()
    }
}
