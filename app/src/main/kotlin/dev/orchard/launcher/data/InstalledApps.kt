package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.AppSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class InstalledApps(private val context: Context, private val scope: CoroutineScope) : AppSource {
    override val apps: StateFlow<List<AppInfo>?> = MutableStateFlow(null)
}
