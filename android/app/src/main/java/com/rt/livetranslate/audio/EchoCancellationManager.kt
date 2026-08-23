package com.rt.livetranslate.audio

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log

private const val TAG = "EchoCancellation"

/**
 * Attaches platform hardware echo cancellation / noise suppression / AGC to
 * an [android.media.AudioRecord] session. [hardwareAecActive] tells the
 * caller whether it can rely on hardware AEC or must fall back to the
 * half-duplex gate.
 */
class EchoCancellationManager {
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    var hardwareAecActive: Boolean = false
        private set

    fun attach(audioSessionId: Int) {
        release()

        if (AcousticEchoCanceler.isAvailable()) {
            aec = AcousticEchoCanceler.create(audioSessionId)?.apply { enabled = true }
            hardwareAecActive = aec?.enabled == true
            Log.d(TAG, "AEC available, enabled=$hardwareAecActive")
        } else {
            hardwareAecActive = false
            Log.d(TAG, "AEC not available on this device")
        }

        if (NoiseSuppressor.isAvailable()) {
            ns = NoiseSuppressor.create(audioSessionId)?.apply { enabled = true }
        }
        if (AutomaticGainControl.isAvailable()) {
            agc = AutomaticGainControl.create(audioSessionId)?.apply { enabled = true }
        }
    }

    fun release() {
        aec?.release(); aec = null
        ns?.release(); ns = null
        agc?.release(); agc = null
        hardwareAecActive = false
    }
}
