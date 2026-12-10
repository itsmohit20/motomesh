package com.example.ride.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioRouteMode(val label: String) {
    HEADSET("Headphones"),
    SPEAKER("Speaker")
}

data class HeadsetStatus(
    val connected: Boolean = false,
    val deviceName: String = "Phone Audio",
    val bluetoothConnected: Boolean = false,
    val wiredConnected: Boolean = false,
    val routeMode: AudioRouteMode = AudioRouteMode.HEADSET
)

/**
 * Manages motorcycle helmet Bluetooth and wired headphone communication routing
 * along with short audible ear-cues when mic mute state changes hands-free.
 */
class HeadsetAudioRouter(context: Context) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null
    private var callAudioActive = false

    private val _status = MutableStateFlow(HeadsetStatus())
    val status: StateFlow<HeadsetStatus> = _status.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    fun startMonitoring() {
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        refreshDevices()
    }

    fun activateIntercomAudio() {
        callAudioActive = true
        acquireCommunicationFocus()
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        }.onFailure {
            Log.w(TAG, "Mode change failed: ${it.message}")
        }
        refreshDevices()
    }

    fun toggleRouteMode() {
        val next = if (_status.value.routeMode == AudioRouteMode.HEADSET) {
            AudioRouteMode.SPEAKER
        } else {
            AudioRouteMode.HEADSET
        }
        _status.value = _status.value.copy(routeMode = next)
        if (callAudioActive) {
            applySelectedRoute()
        }
    }

    fun deactivateIntercomAudio() {
        callAudioActive = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        }
        releaseCommunicationFocus()
    }

    fun stopMonitoring() {
        deactivateIntercomAudio()
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
    }

    fun playMicLiveCue() {
        playHeadsetCue(ToneGenerator.TONE_PROP_ACK, 110, secondTone = ToneGenerator.TONE_PROP_BEEP2)
    }

    fun playMicMutedCue() {
        playHeadsetCue(ToneGenerator.TONE_PROP_NACK, 170, secondTone = null)
    }

    fun playRiderJoinedCue() {
        playHeadsetCue(ToneGenerator.TONE_PROP_BEEP, 95, secondTone = null)
    }

    private fun playHeadsetCue(firstTone: Int, durationMs: Int, secondTone: Int?) {
        mainHandler.post {
            runCatching {
                val generator = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75)
                generator.startTone(firstTone, durationMs)
                if (secondTone != null) {
                    mainHandler.postDelayed({
                        runCatching { generator.startTone(secondTone, 120) }
                        mainHandler.postDelayed({ runCatching { generator.release() } }, 180L)
                    }, durationMs + 75L)
                } else {
                    mainHandler.postDelayed({ runCatching { generator.release() } }, durationMs + 75L)
                }
            }
        }
    }

    private fun refreshDevices() {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outputs.firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
        val wired = outputs.firstOrNull { device ->
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                device.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val preferred = bt ?: wired
        val name = when {
            bt != null -> bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth Helmet"
            wired != null -> wired.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Wired Headphones"
            else -> "No Headphones"
        }

        val currentRoute = _status.value.routeMode
        val updatedRoute = if (preferred != null) AudioRouteMode.HEADSET else currentRoute
        _status.value = HeadsetStatus(
            connected = preferred != null,
            deviceName = name,
            bluetoothConnected = bt != null,
            wiredConnected = wired != null,
            routeMode = updatedRoute
        )
        if (callAudioActive) {
            applySelectedRoute()
        }
    }

    private fun applySelectedRoute() {
        val preferHeadset = _status.value.routeMode == AudioRouteMode.HEADSET
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val chosen = if (preferHeadset) {
                    devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    } ?: devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    } ?: devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    }
                } else {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                }
                if (chosen != null) {
                    audioManager.setCommunicationDevice(chosen)
                }
            } else {
                @Suppress("DEPRECATION")
                if (preferHeadset && _status.value.bluetoothConnected) {
                    audioManager.isSpeakerphoneOn = false
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                } else if (preferHeadset && _status.value.wiredConnected) {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = false
                } else {
                    audioManager.stopBluetoothSco()
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = !preferHeadset
                }
            }
        }
    }

    private fun acquireCommunicationFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener { }
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        }
    }

    private fun releaseCommunicationFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            }
        }
    }

    private companion object {
        const val TAG = "HeadsetAudioRouter"
    }
}
