package dev.orchard.launcher.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dev.orchard.launcher.model.SoundState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How loud the TV is and whether it is muted, whoever changes it. */
internal class SoundWatch(context: Context, private val audio: AudioManager) {
    private val now = MutableStateFlow(read())
    val state: StateFlow<SoundState> = now.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = look()
        }
        // Only Android itself may send these.
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply { CHANGES.forEach(::addAction) }, ContextCompat.RECEIVER_EXPORTED)
    }

    fun look() {
        now.value = read()
    }

    private fun read(): SoundState {
        val muted = audio.isStreamMute(AudioManager.STREAM_MUSIC)
        val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (audio.isVolumeFixed || most <= 0) return SoundState(null, muted)
        val level = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / most.toFloat()
        return SoundState(level, muted || level <= 0f)
    }

    private companion object {
        /** Sent since Android 2 and 6, but missing from the SDK. */
        val CHANGES = listOf("android.media.VOLUME_CHANGED_ACTION", "android.media.STREAM_MUTE_CHANGED_ACTION")
    }
}
