package dev.orchard.launcher.system

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.InputDevice
import androidx.core.content.ContextCompat
import dev.orchard.launcher.model.BluetoothState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Which Bluetooth devices are connected. Headphones and speakers are known to Android's audio system, which tells their
 * names to everyone; all others are only told to apps that may see nearby devices (since Android 12).
 */
internal class BluetoothWatch(private val context: Context, private val scope: CoroutineScope, private val audio: AudioManager) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val now = MutableStateFlow(BluetoothState())
    val state: StateFlow<BluetoothState> = now.asStateFlow()
    private var looking: Job? = null

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = look()
        }
        val changes = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        // Only Android itself may send these, but its Bluetooth service counts as another app.
        ContextCompat.registerReceiver(context, receiver, changes, ContextCompat.RECEIVER_EXPORTED)
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = look()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = look()
        }, Handler(Looper.getMainLooper()))
        look()
    }

    /** Since Android 12 the user has to allow it. */
    val mayAsk: Boolean get() = adapter != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !allowed()

    fun look() {
        looking?.cancel()
        looking = scope.launch {
            now.value = withContext(Dispatchers.IO) { read() }
            // A device is announced a moment before it counts as connected, and before its name is known.
            delay(SETTLE_MS)
            now.value = withContext(Dispatchers.IO) { read() }
        }
    }

    private fun read(): BluetoothState {
        val on = try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            true
        }
        if (!on) return BluetoothState(on = false)
        val heard = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in SPEAKERS }
            // Android gives the TV's own name to a device that has none.
            .map { device -> device.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != Build.MODEL } ?: "Bluetooth Audio" }
        return BluetoothState(on = true, devices = (heard + paired()).distinct())
    }

    private fun allowed() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun paired(): List<String> = if (!allowed()) emptyList() else try {
        val remotes = remotes()
        adapter?.bondedDevices.orEmpty().filter(::isConnected)
            .filterNot { isRemote(it.name, it.bluetoothClass?.deviceClass) || it.name?.trim() in remotes }
            .sortedByDescending { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO }
            .mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }
    } catch (e: SecurityException) {
        Log.i("Orchard", "No Bluetooth devices: $e")
        emptyList()
    }

    /** Names of input devices that have arrows and neither letters, nor a pointer, nor sticks. */
    private fun remotes(): Set<String> = InputDevice.getDeviceIds().toList().mapNotNull(InputDevice::getDevice).filter { device ->
        device.supportsSource(InputDevice.SOURCE_DPAD) && device.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC &&
            listOf(InputDevice.SOURCE_GAMEPAD, InputDevice.SOURCE_JOYSTICK, InputDevice.SOURCE_MOUSE).none(device::supportsSource)
    }.mapTo(HashSet()) { it.name.trim() }

    /** There for every kind of device, but not in the SDK. */
    private fun isConnected(device: BluetoothDevice): Boolean = runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as Boolean }.getOrDefault(false)

    companion object {
        private const val SETTLE_MS = 1_500L
        private val SPEAKERS = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )

        /** Peripherals of the kind "remote control", in Bluetooth's own numbering. */
        private const val REMOTE_CLASS = 0x50C
        private val remoteNames = Regex("""remote|\brc|\brcu\b""", RegexOption.IGNORE_CASE)

        /** The TV's own remote is always connected, so it says nothing. */
        fun isRemote(name: String?, deviceClass: Int?) = deviceClass == REMOTE_CLASS || name != null && remoteNames.containsMatchIn(name)
    }
}
