package dev.orchard.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import dev.orchard.launcher.data.ShelfBuilder.Companion.itemId
import dev.orchard.launcher.data.ShelfBuilder.Companion.resumeKey
import dev.orchard.launcher.data.ShelfBuilder.Companion.watchedAt
import dev.orchard.launcher.model.SettingsStore
import dev.orchard.launcher.model.ShelfContent
import dev.orchard.launcher.model.ShelfItem
import dev.orchard.launcher.model.ShelfSource
import dev.orchard.launcher.model.SmartTubeState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/** Continue Watching and channels of every app, from the database Android TV apps publish to. */
class TvShelfSource(
    private val context: Context,
    private val scope: CoroutineScope,
    settings: SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ShelfSource {
    private val reader = TvListingsReader(context.contentResolver)
    private val listings = MutableStateFlow(TvListings.None)
    private val reads = Channel<Unit>(Channel.CONFLATED)

    /** Titles the user hid -> how recently they had been watched then. Other apps' rows are not ours to delete. */
    private val dismissed = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val dismissedFile = JsonFile(File(context.filesDir, "dismissed.json"), MapSerializer(String.serializer(), Long.serializer()), scope, io)

    private val state = MutableStateFlow<Map<String, ShelfContent>>(emptyMap())
    override val shelves: StateFlow<Map<String, ShelfContent>> = state.asStateFlow()

    private val access = MutableStateFlow(checkAccess())
    override val hasAccess: StateFlow<Boolean> = access.asStateFlow()

    private var observing = false
    private var settling: Job? = null

    private val youtube = SmartTube(context)
    private val youtubeState = MutableStateFlow(SmartTubeState.Missing)
    override val smartTube: StateFlow<SmartTubeState> = youtubeState.asStateFlow()

    /** The home screen came up, or a retry is due: not merely some app writing its rows. */
    @Volatile private var mayWake = false
    @Volatile private var retries = 0
    @Volatile private var retry: Job? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            // Apps write their rows one by one. The timer is not restarted, so a chatty app cannot starve us.
            if (settling?.isActive == true) return
            settling = scope.launch {
                delay(SETTLE_MS)
                reads.trySend(Unit)
            }
        }
    }

    init {
        scope.launch(io) {
            dismissedFile.read()?.let { saved -> dismissed.update { saved + it } }
            for (signal in reads) read()
        }
        val choice = settings.settings.map { ShelfChoice(it.showContinueWatching, it.showChannels, it.mutedShelves) }.distinctUntilChanged()
        scope.launch(io) {
            combine(listings, dismissed, choice) { listings, dismissed, choice -> ShelfBuilder(choice, dismissed, System.currentTimeMillis()).build(listings) }
                .collect { next ->
                    val old = state.value
                    // Equal content keeps its instance, so an app updating its rows does not redraw the others.
                    state.value = next.mapValues { (name, content) -> old[name]?.takeIf { it == content } ?: content }
                }
        }
        refresh()
    }

    override fun refresh() {
        retries = 0
        look()
    }

    private fun look() {
        access.value = checkAccess()
        observe()
        mayWake = true
        reads.trySend(Unit)
    }

    override fun dismiss(item: ShelfItem) {
        val titles = listings.value.run { watchNext + programs }
        val key = titles.firstOrNull { it.itemId == item.id }?.resumeKey ?: return
        val watchedAt = titles.filter { it.resumeKey == key }.maxOf { it.watchedAt }
        dismissed.update { old ->
            // Oldest first; forgetting one from hundreds of titles ago at worst shows it again.
            (old - key + (key to watchedAt)).entries.toList().takeLast(MAX_DISMISSED).associate { it.key to it.value }
        }
        dismissedFile.write(dismissed.value)
    }

    private fun read() {
        if (!access.value) {
            listings.value = TvListings.None
            return
        }
        try {
            val next = reader.read().copy(youtubePlayers = youtubePlayers())
            listings.value = next
            wakeSmartTube(next)
        } catch (e: Exception) {
            // The provider died or was updated mid-read. What we have is still the best guess.
            Log.w("Orchard", "Could not read TV listings", e)
        }
    }

    /** Apps that claim youtube.com links for themselves; a browser opens any link and names no site. */
    private fun youtubePlayers(): Set<String> {
        val link = Intent(Intent.ACTION_VIEW, "https://www.youtube.com/watch?v=aqz-KE-bpKQ".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        return context.packageManager.queryIntentActivities(link, PackageManager.GET_RESOLVED_FILTER or PackageManager.MATCH_ALL)
            .filter { found -> found.filter?.authoritiesIterator()?.asSequence()?.any { it.host.endsWith("youtube.com") } == true }
            .mapTo(HashSet()) { it.activityInfo.packageName }
    }

    private fun wakeSmartTube(listings: TvListings) {
        val wake = mayWake
        mayWake = false
        val state = youtube.state(listings, search = wake)
        youtubeState.value = state
        if (!wake) return
        youtube.wake(state)
        // Right after the TV starts there is often no network yet, and SmartTube would only try again much later.
        if (state != SmartTubeState.Silent || retries >= MAX_RETRIES || retry?.isActive == true) return
        retries++
        retry = scope.launch {
            delay(SmartTube.RETRY_MS + SETTLE_MS)
            retry = null
            look()
        }
    }

    private fun checkAccess() = context.checkSelfPermission(READ_TV_LISTINGS) == PackageManager.PERMISSION_GRANTED

    private fun observe() {
        if (observing) return
        try {
            TvListingsReader.TABLES.forEach { context.contentResolver.registerContentObserver(it, true, observer) }
            observing = true
        } catch (_: SecurityException) {
            // No TV provider on this device, or it is not up yet; the next refresh tries again.
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    companion object {
        /** A runtime permission declared by the TV provider, hence missing from the SDK. */
        const val READ_TV_LISTINGS = "android.permission.READ_TV_LISTINGS"

        private const val SETTLE_MS = 500L
        private const val MAX_RETRIES = 5
        private const val MAX_DISMISSED = 300
    }
}
