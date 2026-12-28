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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {
    private lateinit var launcher: LauncherState
    private lateinit var keys: KeyRouter

    /** Main thread plus Compose's frame clock, which animations started outside composition need. */
    private val uiScope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as OrchardApp
        app.attach(this)
        launcher = LauncherState(app.services, uiScope)
        keys = KeyRouter(launcher)
        window.setFormat(PixelFormat.OPAQUE)
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        val grabber = WindowGrabber(window)
        setContent { LauncherRoot(launcher, grabber, app.glassTier(launcher.settings.glass)) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME) && launcher.resumed) launcher.onHomePressed()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        if (!launcher.textInputActive && keys.dispatch(event)) true else super.dispatchKeyEvent(event)

    override fun onResume() {
        super.onResume()
        launcher.onResume()
    }

    override fun onPause() {
        keys.cancel()
        launcher.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        uiScope.cancel()
        (application as OrchardApp).detach(this)
        super.onDestroy()
    }
}
