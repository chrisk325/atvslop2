package dev.orchard.launcher.system

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import dev.orchard.launcher.model.BluetoothState
import dev.orchard.launcher.model.SoundState
import dev.orchard.launcher.ui.overlay.Glyphs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DeviceWatchTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val audio = context.getSystemService(AudioManager::class.java)

    @Test fun `muting the TV with its own remote is noticed`() {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        val watch = SoundWatch(context, audio)
        assertEquals(SoundState(1f, muted = false), watch.state.value)
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
        context.sendBroadcast(Intent("android.media.STREAM_MUTE_CHANGED_ACTION"))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(watch.state.value.muted)
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        context.sendBroadcast(Intent("android.media.VOLUME_CHANGED_ACTION"))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("no sound at all counts as muted", watch.state.value.muted)
    }

    @Test fun `the TV's remote is not what is connected`() {
        assertTrue(BluetoothWatch.isRemote("Anything", 0x50C))
        for (name in listOf("MI RC", "Google Remote", "RemoteB008", "SONY TV RC MIC 001", "B12 RCU")) assertTrue(name, BluetoothWatch.isRemote(name, null))
        for (name in listOf("WH-1000XM4", "JBL Flip 5", "Xbox Wireless Controller", "Marcus's AirPods", "Soundcore")) assertFalse(name, BluetoothWatch.isRemote(name, 0x404))
    }

    @Test fun `icons tell how things stand`() {
        assertSame(Glyphs.Bluetooth, Glyphs.of(BluetoothState()))
        assertSame(Glyphs.BluetoothOff, Glyphs.of(BluetoothState(on = false)))
        assertSame(Glyphs.BluetoothConnected, Glyphs.of(BluetoothState(devices = listOf("JBL Flip 5"))))
        assertEquals("JBL Flip 5, Gamepad", BluetoothState(devices = listOf("JBL Flip 5", "Gamepad")).names)
        assertSame(Glyphs.Muted, Glyphs.of(SoundState(0.4f, muted = true)))
        assertSame(Glyphs.Sound, Glyphs.of(SoundState(0.4f)))
    }
}
