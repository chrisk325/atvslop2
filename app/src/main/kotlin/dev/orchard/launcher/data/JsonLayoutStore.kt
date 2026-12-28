package dev.orchard.launcher.data

import android.content.Context
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.AppSource
import dev.orchard.launcher.model.HomeLayout
import dev.orchard.launcher.model.LayoutStore
import dev.orchard.launcher.model.SettingsStore
import dev.orchard.launcher.model.followRenames
import dev.orchard.launcher.model.reconcile
import dev.orchard.launcher.model.withNew
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Where every app sits. Confined to the main thread, like the UI that edits it. */
class JsonLayoutStore(
    context: Context,
    scope: CoroutineScope,
    apps: AppSource,
    settings: SettingsStore,
    io: CoroutineDispatcher = Dispatchers.IO,
) : LayoutStore {
    private val file = JsonFile(File(context.filesDir, "layout.json"), HomeLayout.serializer(), scope, io)
    private val state = MutableStateFlow<HomeLayout?>(null)
    override val layout: StateFlow<HomeLayout?> = state.asStateFlow()

    /**
     * The arrangement as the user left it, and what is saved. It still names apps that are missing right now, so apps on
     * a drive that mounts late, or squeezed out by a narrower Dock, go back to their places. [layout] is this minus those.
     */
    private var arranged: HomeLayout? = null
    private var installed: List<AppInfo> = emptyList()
    private var columns = 0

    init {
        scope.launch {
            arranged = withContext(io) { file.read() }
            combine(
                apps.apps.filterNotNull().distinctUntilChanged { old, new -> old.map { it.id } == new.map { it.id } },
                settings.settings.map { it.columns }.distinctUntilChanged(),
                ::Pair,
            ).collect { (list, columns) ->
                installed = list
                this@JsonLayoutStore.columns = columns
                arrange(arranged ?: DefaultLayout.create(list, columns))
            }
        }
    }

    override fun update(transform: (HomeLayout) -> HomeLayout) {
        val now = state.value ?: return
        val next = transform(now).reconcile(installed.map { it.id }, columns)
        if (next != now) arrange(next)
    }

    override fun reset() {
        if (state.value != null) arrange(DefaultLayout.create(installed, columns))
    }

    private fun arrange(wanted: HomeLayout) {
        val ids = installed.map { it.id }
        val next = wanted.followRenames(ids).withNew(ids)
        state.value = next.reconcile(ids, columns)
        if (next != arranged) {
            arranged = next
            file.write(next)
        }
    }
}
