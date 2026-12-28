package dev.orchard.launcher.system

import android.service.notification.NotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Android only shows media sessions to apps with notification access. This exists to hold it; notifications are ignored. */
class NowPlayingListener : NotificationListenerService() {
    override fun onListenerConnected() {
        state.value = true
    }

    override fun onListenerDisconnected() {
        state.value = false
    }

    companion object {
        private val state = MutableStateFlow(false)
        val connected: StateFlow<Boolean> get() = state
    }
}
