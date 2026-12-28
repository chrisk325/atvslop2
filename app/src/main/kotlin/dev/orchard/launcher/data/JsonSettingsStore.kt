package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class JsonSettingsStore(private val context: Context, private val scope: CoroutineScope) : SettingsStore {
    override val settings: StateFlow<LauncherSettings> = MutableStateFlow(LauncherSettings())
    override fun update(transform: (LauncherSettings) -> LauncherSettings) {}
}
