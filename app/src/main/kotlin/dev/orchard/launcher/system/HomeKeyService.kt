package dev.orchard.launcher.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.orchard.launcher.OrchardApp
import dev.orchard.launcher.input.SpareButtons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Makes the Home button lead here on TVs that will not change their default launcher. It sees which app is in front and
 * the Home button, and nothing else: it cannot read what is on screen.
 */
class HomeKeyService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val presses = HomePressClassifier()
    private val checkHeld = Runnable { act(presses.held(SystemClock.uptimeMillis())) }

    /** Apps ask which services there are when one is switched on; by then this one has to have finished introducing itself. */
    private val settled = Runnable { listen() }
    private val homeActivities = HashMap<String, Set<String>>()
    private val services by lazy { (application as OrchardApp).services }
    private var scope: CoroutineScope? = null
    private var frontPackage: CharSequence? = null
    private var frontClass: CharSequence? = null

    /** A button that has just been learnt: its release is not a press. */
    private var learnt = SpareButtons.NONE

    override fun onServiceConnected() {
        running = this
        scope = MainScope().also { scope ->
            scope.launch {
                services.settings.settings.map { it.homeButtonOverride }.distinctUntilChanged().collect(::filterKeys)
            }
        }
        handler.postDelayed(settled, SETTLE_MS)
        if (firstConnectionSinceBoot() && services.settings.settings.value.homeButtonOverride) HomeRequests.deliver(this, HomeRequest.Home)
    }

    /**
     * Listens for windows only while another app is in front. For as long as any service gives feedback, everything drawn
     * describes itself to it many times a second, in case it is a screen reader; on a slow TV that alone costs the
     * launcher its smoothness. Without a feedback type this service only gets keys, and nothing is described for it.
     */
    private fun listen() {
        val info = serviceInfo ?: return
        val type = if (inFront) 0 else AccessibilityServiceInfo.FEEDBACK_GENERIC
        if (info.feedbackType == type) return
        info.feedbackType = type
        serviceInfo = info
    }

    /** With the takeover off, no key should make a detour through this process. */
    private fun filterKeys(on: Boolean) {
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        info.flags = if (on) info.flags or flag else info.flags and flag.inv()
        serviceInfo = info
    }

    /**
     * After a restart the stock launcher is up before this service is, so there is no window change to react to.
     * False the very first time, when the user has only just switched the service on.
     */
    private fun firstConnectionSinceBoot(): Boolean {
        val boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0)
        val prefs = getSharedPreferences("system", Context.MODE_PRIVATE)
        val last = prefs.getInt(LAST_BOOT, -1)
        if (last != boot) prefs.edit().putInt(LAST_BOOT, boot).apply()
        return last != -1 && last != boot
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return onOtherKey(event)
        val now = SystemClock.uptimeMillis()
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                act(presses.down(now))
                handler.postDelayed(checkHeld, presses.longMs)
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(checkHeld)
                if (event.isCanceled) presses.cancel() else act(presses.up(now))
            }
        }
        return true
    }

    /**
     * The button chosen for the App Switcher works in every app. All others pass through untouched and unrecorded, except
     * while the user is choosing one: some buttons are handled by Android itself and would never reach the launcher.
     */
    private fun onOtherKey(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && SpareButtons.isSpare(event.keyCode)) {
            if (HomeRequests.learner?.invoke(event.keyCode) == true) {
                learnt = event.keyCode
                return true
            }
        }
        if (event.keyCode == learnt) {
            if (event.action == KeyEvent.ACTION_UP) learnt = SpareButtons.NONE
            return true
        }
        if (event.keyCode == SpareButtons.NONE || event.keyCode != services.settings.settings.value.switcherButton) return false
        // In front, the launcher sees the button itself and can also close the App Switcher with it.
        if (HomeRequests.receiver != null) return false
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) HomeRequests.deliver(this, HomeRequest.Switcher)
        return true
    }

    private fun act(press: HomePress?) {
        if (press != null) HomeRequests.deliver(this, press.request())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val eventPackage = event.packageName ?: return
        val eventClass = event.className ?: return
        if (eventClass.contentEquals(frontClass) && eventPackage.contentEquals(frontPackage)) return
        frontPackage = eventPackage
        frontClass = eventClass

        val name = eventPackage.toString()
        if (name == packageName) {
            takeover.returned()
        } else if (StockLaunchers.isHome(name, eventClass.toString(), homeActivities.getOrPut(name) { homeActivitiesOf(name) })) {
            if (services.settings.settings.value.homeButtonOverride && takeover.shouldReplace(name, SystemClock.uptimeMillis())) {
                HomeRequests.deliver(this, HomeRequest.Home)
            }
        } else {
            services.recents.recordPackage(name)
        }
    }

    private fun homeActivitiesOf(name: String): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(name)
        // Settings registers a placeholder home with a negative priority for the moments before the user unlocks.
        return packageManager.queryIntentActivities(home, 0).filter { it.priority >= 0 }.mapTo(HashSet()) { it.activityInfo.name }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        handler.removeCallbacks(settled)
        handler.removeCallbacks(checkHeld)
        scope?.cancel()
        return super.onUnbind(intent)
    }

    fun sleep(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    fun powerMenu(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)

    companion object {
        private const val LAST_BOOT = "last_boot"
        private const val SETTLE_MS = 1_500L

        /** The service while Android has it switched on. */
        var running: HomeKeyService? = null
            private set

        /** Our own window is on screen. */
        private var inFront = false

        fun launcherInFront(yes: Boolean) {
            inFront = yes
            if (yes) takeover.returned()
            running?.run {
                if (yes) frontPackage = null
                handler.removeCallbacks(settled)
                listen()
            }
        }

        /** Shared with the launcher, which reports the apps it opens. */
        val takeover = TakeoverGuard()
    }
}
