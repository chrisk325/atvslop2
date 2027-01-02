package dev.orchard.launcher

import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.AndroidUiDispatcher
import dev.orchard.launcher.design.WindowGrabber
import dev.orchard.launcher.input.KeyRouter
import dev.orchard.launcher.input.SpareButtons
import dev.orchard.launcher.system.HomeRequest
import dev.orchard.launcher.system.HomeRequests
import dev.orchard.launcher.system.PerformanceGovernor
import dev.orchard.launcher.system.hasScreenReader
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

    private val accessibility by lazy { getSystemService(AccessibilityManager::class.java) }
    private val servicesChanged = AccessibilityManager.AccessibilityStateChangeListener { launcher.described = hasScreenReader() }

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
        typing(false)
        launcher.onTyping = ::typing
        accessibility.addAccessibilityStateChangeListener(servicesChanged)
        requestSmoothestMode(window)
        val grabber = WindowGrabber(window)
        setContent { LauncherRoot(launcher, grabber, governor.tier(launcher.settings.glass)) }
        if (savedInstanceState == null) HomeRequest.of(intent)?.let(::handle)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val request = HomeRequest.of(intent) ?: HomeRequest.Home.takeIf { intent.hasCategory(Intent.CATEGORY_HOME) } ?: return
        // Android pauses a window before handing it an intent, so `resumed` is false here even when the user was looking at us.
        if (request != HomeRequest.Home || !wasAway) handle(request) else launcher.onHomeFromApp()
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
        if (!typed(event) && (launcher.textInputActive || !keys.dispatch(event))) return super.dispatchKeyEvent(event)
        // Compose would only look at what the button changed after the next frame.
        Snapshot.sendApplyNotifications()
        return true
    }

    /** Letters and numbers that go into the search instead of being buttons. */
    private fun typed(event: KeyEvent): Boolean {
        if (launcher.topOverlay?.overlay != Overlay.Search || event.keyCode == launcher.settings.switcherButton) return false
        val deletes = event.keyCode == KeyEvent.KEYCODE_DEL
        if (!deletes && event.unicodeChar < ' '.code) return false
        return event.action != KeyEvent.ACTION_DOWN || launcher.type(if (deletes) null else event.unicodeChar.toChar().toString())
    }

    /**
     * Every press makes a detour through the on-screen keyboard's process first, which on a slow TV can take longer than
     * a frame. While nothing is being typed the window therefore says it has no use for a keyboard.
     */
    private fun typing(on: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        if (on) window.clearFlags(flag) else window.addFlags(flag)
    }

    override fun onResume() {
        super.onResume()
        wasAway = false
        launcher.onResume()
        launcher.described = hasScreenReader()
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
        accessibility.removeAccessibilityStateChangeListener(servicesChanged)
        uiScope.cancel()
        (application as OrchardApp).detach(this)
        super.onDestroy()
    }
}
