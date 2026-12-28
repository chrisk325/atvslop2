package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.AppSource
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LayoutStore
import dev.orchard.launcher.model.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class JsonLayoutStore(private val context: Context, private val scope: CoroutineScope, private val apps: AppSource, private val settings: SettingsStore) : LayoutStore {
    override val layout: StateFlow<HomeLayout?> = MutableStateFlow(null)
    override fun update(transform: (HomeLayout) -> HomeLayout) {}
    override fun reset() {}
}
