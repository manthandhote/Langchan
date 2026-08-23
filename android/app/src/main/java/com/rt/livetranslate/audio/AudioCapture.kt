package com.rt.livetranslate.audio

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

const val CAPTURE_SAMPLE_RATE = 16_000
private const val CHUNK_MS = 100
const val CAPTURE_CHUNK_SAMPLES = CAPTURE_SAMPLE_RATE * CHUNK_MS / 1000 // 1600 samples
const val CAPTURE_CHUNK_BYTES = CAPTURE_CHUNK_SAMPLES * 2 // 3200 bytes, 16-bit PCM

/**
 * Captures 16kHz mono PCM16 audio in fixed 100ms chunks and hands each one
 * to [onChunk] immediately (no batching, so the network layer can forward it
 * without adding its own latency).
 */
class AudioCapture(
    private val audioSource: Int,
    private val onChunk: (ByteArray) -> Unit,
) {
    private var audioRecord: AudioRecord? = null
    private var job: Job? = null

    val audioSessionId: Int?
        get() = audioRecord?.audioSessionId

    @SuppressLint("MissingPermission")
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(scope: CoroutineScope) {
        val minBuffer = AudioRecord.getMinBufferSize(
            CAPTURE_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        // At least a couple of chunks of headroom so the OS buffer doesn't
        // underrun between our read() calls.
        val bufferSize = maxOf(minBuffer, CAPTURE_CHUNK_BYTES * 4)

        val record = AudioRecord(
            audioSource,
            CAPTURE_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord failed to initialize (source=$audioSource)")
        }

        audioRecord = record
        record.startRecording()

        job = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(CAPTURE_CHUNK_BYTES)
            while (isActive) {
                val read = record.read(buffer, 0, buffer.size)
                if (read == CAPTURE_CHUNK_BYTES) {
                    onChunk(buffer.copyOf())
                } else if (read < 0) {
                    break // AudioRecord error code
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        audioRecord?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
                // already stopped
            }
            it.release()
        }
        audioRecord = null
    }

    companion object {
        /** Cleaner far-field pickup; used when the other person's audio comes through headphones. */
        const val SOURCE_HEADPHONES = MediaRecorder.AudioSource.VOICE_RECOGNITION

        /** Engages the platform hardware echo canceller; used when routing to the loudspeaker. */
        const val SOURCE_SPEAKER = MediaRecorder.AudioSource.VOICE_COMMUNICATION
    }
}
