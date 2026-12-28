package dev.orchard.launcher.system

import android.content.Context
import dev.orchard.launcher.model.NowPlaying
import dev.orchard.launcher.model.NowPlayingSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MediaSessionNowPlaying(private val context: Context, private val scope: CoroutineScope) : NowPlayingSource {
    override val nowPlaying: StateFlow<NowPlaying?> = MutableStateFlow(null)
    override val hasAccess: Boolean get() = false
    override fun playPause() {}
    override fun next() {}
    override fun previous() {}
}
