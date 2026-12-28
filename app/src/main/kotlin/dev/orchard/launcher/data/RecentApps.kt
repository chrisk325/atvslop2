package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.AppSource
import dev.orchard.launcher.model.RecentApp
import dev.orchard.launcher.model.RecentsSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class RecentApps(private val context: Context, private val scope: CoroutineScope, private val apps: AppSource) : RecentsSource {
    override val recents: StateFlow<List<RecentApp>> = MutableStateFlow(emptyList())
    override fun record(appId: String) {}
    override fun recordPackage(packageName: String) {}
    override fun close(appId: String) {}
    override fun closeAll() {}
}
