package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.LauncherSettings
import dev.orchard.launcher.model.SettingsStore
import dev.orchard.launcher.model.tidy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Reads its (tiny) file on creation, because the very first frame already depends on the settings. */
class JsonSettingsStore(context: Context, scope: CoroutineScope, io: CoroutineDispatcher = Dispatchers.IO) : SettingsStore {
    private val file = JsonFile(File(context.filesDir, "settings.json"), LauncherSettings.serializer(), scope, io)
    private val state = MutableStateFlow((file.read() ?: LauncherSettings()).sane())
    override val settings: StateFlow<LauncherSettings> = state.asStateFlow()

    override fun update(transform: (LauncherSettings) -> LauncherSettings) {
        val next = transform(state.value).sane()
        if (next == state.value) return
        state.value = next
        file.write(next)
    }

    private fun LauncherSettings.sane() = copy(columns = columns.coerceIn(LauncherSettings.FEWEST_COLUMNS, LauncherSettings.MOST_COLUMNS), topBar = topBar.tidy(), screensaverMinutes = screensaverMinutes.coerceAtLeast(0))
}
