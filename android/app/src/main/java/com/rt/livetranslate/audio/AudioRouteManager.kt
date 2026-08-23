package com.rt.livetranslate.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.rt.livetranslate.core.OutputRoute

/**
 * Decides the actual physical output (speaker vs earpiece vs headphones) for
 * a requested [OutputRoute] and puts [AudioManager] into the right mode.
 *
 * Headphones (wired or Bluetooth) always win regardless of the requested
 * route, since the whole point of AUTO/SPEAKER/EARPIECE is choosing between
 * the phone's own transducers.
 */
class AudioRouteManager(private val context: Context) {
    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun hasWiredOrBluetoothHeadset(): Boolean {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }

    /** Returns true if the effective route ended up being the phone's own loudspeaker. */
    fun applyRoute(requested: OutputRoute): Boolean {
        val headsetPresent = hasWiredOrBluetoothHeadset()

        if (headsetPresent) {
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = false
            return false
        }

        return when (requested) {
            OutputRoute.EARPIECE -> {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                audioManager.isSpeakerphoneOn = false
                false
            }
            OutputRoute.SPEAKER, OutputRoute.AUTO -> {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                audioManager.isSpeakerphoneOn = true
                true
            }
        }
    }

    fun reset() {
        audioManager.mode = AudioManager.MODE_NORMAL
        audioManager.isSpeakerphoneOn = false
    }
}
