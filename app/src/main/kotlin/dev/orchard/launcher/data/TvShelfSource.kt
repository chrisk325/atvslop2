package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.SettingsStore
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TvShelfSource(private val context: Context, private val scope: CoroutineScope, private val settings: SettingsStore) : ShelfSource {
    override val shelves: StateFlow<Map<String, ShelfContent>> = MutableStateFlow(emptyMap())
    override val hasAccess: StateFlow<Boolean> = MutableStateFlow(false)
    override fun refresh() {}
    override fun dismiss(item: ShelfItem) {}
}
