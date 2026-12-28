package dev.orchard.launcher.data

import android.app.ActivityManager
import android.content.Context
import dev.orchard.launcher.BuiltIn
import dev.orchard.launcher.model.AppInfo
import dev.orchard.launcher.model.AppSource
import dev.orchard.launcher.model.RecentApp
import dev.orchard.launcher.model.RecentsSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Recently used apps for the App Switcher. Confined to the main thread. */
class RecentApps(
    private val context: Context,
    private val scope: CoroutineScope,
    private val apps: AppSource,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : RecentsSource {
    @Serializable
    private class Use(val appId: String, val at: Long)

    private val file = JsonFile(File(context.filesDir, "recents.json"), ListSerializer(Use.serializer()), scope, io)
    private var uses: List<Use> = emptyList()
    private val state = MutableStateFlow<List<RecentApp>>(emptyList())
    override val recents: StateFlow<List<RecentApp>> = state.asStateFlow()

    init {
        scope.launch {
            val saved = withContext(io) { file.read() }.orEmpty()
            uses = (uses + saved).distinctBy { it.appId }
            apps.apps.collect { publish() }
        }
    }

    override fun record(appId: String) {
        if (appId == BuiltIn.Settings || packageOf(appId) == context.packageName) return
        uses = (listOf(Use(appId, System.currentTimeMillis())) + uses.filter { it.appId != appId }).take(LIMIT)
        changed()
    }

    override fun recordPackage(packageName: String) {
        if (packageName == context.packageName) return
        // The accessibility service reports every window; most of them belong to the app already on top.
        if (uses.firstOrNull()?.let { packageOf(it.appId) == packageName } == true) return
        val app = apps.apps.value?.firstOrNull { it.packageName == packageName } ?: return
        record(app.id)
    }

    override fun close(appId: String) {
        val list = apps.apps.value.orEmpty()
        val closed = uses.filter { (current(it.appId, list)?.id ?: it.appId) == appId }
        if (closed.isEmpty()) return
        uses = uses - closed.toSet()
        changed()
        stop(closed)
    }

    override fun closeAll() {
        val closed = uses
        uses = emptyList()
        changed()
        stop(closed)
    }

    private fun stop(closed: List<Use>) {
        scope.launch(io) {
            val manager = context.getSystemService(ActivityManager::class.java)
            closed.forEach { runCatching { manager.killBackgroundProcesses(packageOf(it.appId)) } }
        }
    }

    private fun changed() {
        publish()
        file.write(uses)
    }

    private fun publish() {
        val list = apps.apps.value ?: return
        val next = uses.mapNotNull { use -> current(use.appId, list)?.let { RecentApp(it.id, use.at) } }.distinctBy { it.appId }
        val old = state.value
        val same = next.size == old.size && next.indices.all { next[it].appId == old[it].appId && next[it].lastUsed == old[it].lastUsed }
        if (!same) state.value = next
    }

    /** Apps that offer several icons switch to another launcher component; it is still the same app. */
    private fun current(appId: String, list: List<AppInfo>): AppInfo? =
        list.firstOrNull { it.id == appId } ?: list.firstOrNull { it.packageName == packageOf(appId) }

    private companion object {
        const val LIMIT = 12
        fun packageOf(appId: String) = appId.substringBefore('/')
    }
}
