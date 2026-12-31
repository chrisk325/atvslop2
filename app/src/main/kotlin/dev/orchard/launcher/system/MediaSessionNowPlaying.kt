package dev.orchard.launcher.system

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.scale
import dev.orchard.launcher.data.Quiet
import dev.orchard.launcher.design.toGpu
import dev.orchard.launcher.model.ArtworkLoader
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.model.NowPlayingSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Follows whatever is playing on the TV through its media session. Entirely callback driven. */
class MediaSessionNowPlaying(
    private val context: Context,
    private val scope: CoroutineScope,
    private val artwork: ArtworkLoader,
) : NowPlayingSource {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, NowPlayingListener::class.java)
    private val state = MutableStateFlow<NowPlaying?>(null)
    private var watched = emptyList<Watched>()
    private var current: Watched? = null

    override val nowPlaying: StateFlow<NowPlaying?> get() = state
    override val hasAccess: Boolean get() = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }

    init {
        scope.launch { NowPlayingListener.connected.collect { if (it) begin() else end() } }
    }

    private fun begin() {
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener)
            follow(sessions.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Access was withdrawn between connecting and asking.
            end()
        }
    }

    private fun end() {
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        follow(emptyList())
    }

    private fun follow(controllers: List<MediaController>) {
        val kept = watched.filter { old -> controllers.any { it.sessionToken == old.controller.sessionToken } }
        (watched - kept.toSet()).forEach { it.stop() }
        watched = controllers.filter { it.packageName != context.packageName }.map { controller ->
            kept.firstOrNull { it.controller.sessionToken == controller.sessionToken } ?: Watched(controller).also { it.start() }
        }
        publish()
    }

    /** Something playing wins; otherwise stay with what was last shown while it can still be resumed. */
    private fun publish() {
        val live = watched.filter { it.isLive }
        val best = live.firstOrNull { it.isPlaying } ?: current?.takeIf { it in live } ?: live.firstOrNull()
        current = best
        state.value = best?.run { NowPlaying(controller.packageName, title!!, artist, art, isPlaying) }
    }

    override fun playPause() {
        val session = current ?: return
        session.controller.transportControls.run { if (session.isPlaying) pause() else play() }
    }

    override fun next() {
        current?.controller?.transportControls?.skipToNext()
    }

    override fun previous() {
        current?.controller?.transportControls?.skipToPrevious()
    }

    private inner class Watched(val controller: MediaController) : MediaController.Callback() {
        var title: String? = null
        var artist: String? = null
        var art: ImageBitmap? = null
        var isPlaying = false
        private var isPaused = false
        private var artKey: Any? = null
        private var artJob: Job? = null

        val isLive: Boolean get() = title != null && (isPlaying || isPaused)

        fun start() {
            controller.registerCallback(this)
            read(controller.playbackState)
            read(controller.metadata)
        }

        fun stop() {
            controller.unregisterCallback(this)
            artJob?.cancel()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // Players report their position this way too, some of them every second.
            if (read(state)) publish()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            read(metadata)
            publish()
        }

        override fun onSessionDestroyed() {
            follow(watched.map { it.controller }.filter { it.sessionToken != controller.sessionToken })
        }

        private fun read(state: PlaybackState?): Boolean {
            val playing = when (state?.state) {
                PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING -> true
                else -> false
            }
            val paused = state?.state == PlaybackState.STATE_PAUSED
            val changed = playing != isPlaying || paused != isPaused
            isPlaying = playing
            isPaused = paused
            return changed
        }

        private fun read(metadata: MediaMetadata?) {
            fun text(vararg keys: String) = keys.firstNotNullOfOrNull { key -> metadata?.getText(key)?.toString()?.takeIf { it.isNotBlank() } }
            title = text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE)
            artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            val picture = ART_KEYS.firstNotNullOfOrNull { metadata?.getBitmap(it) }
            val link = ART_URI_KEYS.firstNotNullOfOrNull { metadata?.getString(it) }?.takeIf { it.startsWith("https:") || it.startsWith("http:") }
            // The same picture arrives as a new object each time, so it is told apart by what it belongs to.
            val key: Any? = link ?: picture?.let { Triple(title, it.width, it.height) }
            if (key == artKey) return
            artKey = key
            art = null
            artJob?.cancel()
            if (key != null) artJob = scope.launch {
                art = (if (picture != null) withContext(Quiet) { picture.thumbnail() } else artwork.thumbnail(link!!, ART_SIZE, ART_SIZE)) ?: return@launch
                if (current === this@Watched) publish()
            }
        }
    }

    private fun Bitmap.thumbnail(): ImageBitmap {
        val side = minOf(width, height)
        val square = Bitmap.createBitmap(this, (width - side) / 2, (height - side) / 2, side, side)
        val size = minOf(side, ART_SIZE)
        val soft = if (square.config == Bitmap.Config.HARDWARE) square.copy(Bitmap.Config.ARGB_8888, false) else square
        // toGpu recycles what it is given, and an unscaled picture may still belong to the session.
        return (if (size == side) soft.copy(Bitmap.Config.ARGB_8888, false) else soft.scale(size, size)).toGpu()
    }

    private companion object {
        const val ART_SIZE = 320
        val ART_KEYS = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val ART_URI_KEYS = listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        )
    }
}
