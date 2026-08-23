package com.rt.livetranslate.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

const val PLAYBACK_SAMPLE_RATE = 24_000

// Jitter buffer window: enough to smooth network hiccups without eating the
// Live API's latency advantage. Do not raise this "to make it smoother."
private const val JITTER_BUFFER_MS = 250
private const val JITTER_BUFFER_BYTES = PLAYBACK_SAMPLE_RATE * 2 * JITTER_BUFFER_MS / 1000

/**
 * Streams translated PCM16 audio out through [AudioTrack] with a small jitter
 * buffer. [isPlaying] is exposed so the echo half-duplex gate can mute
 * capture while output is audible.
 */
class AudioPlayback(
    private val usage: Int, // AudioAttributes.USAGE_VOICE_COMMUNICATION or USAGE_MEDIA
    private val onPlaybackStateChanged: (Boolean) -> Unit = {},
) {
    private var audioTrack: AudioTrack? = null
    private var job: Job? = null
    private val queue = Channel<ByteArray>(capacity = Channel.UNLIMITED)

    @Volatile var isPlaying: Boolean = false
        private set(value) {
            if (field != value) {
                field = value
                onPlaybackStateChanged(value)
            }
        }

    fun start(scope: CoroutineScope) {
        val minBuffer = AudioTrack.getMinBufferSize(
            PLAYBACK_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufferSize = maxOf(minBuffer, JITTER_BUFFER_BYTES * 2)

        val track = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(PLAYBACK_SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            bufferSize,
            AudioTrack.MODE_STREAM,
            AudioTrack.SESSION_ID_GENERATE,
        )
        audioTrack = track
        track.play()

        job = scope.launch(Dispatchers.IO) {
            val pending = mutableListOf<ByteArray>()
            var pendingBytes = 0
            var primed = false
            for (chunk in queue) {
                if (!primed) {
                    // Hold the first chunks back until the jitter buffer has
                    // filled once, then flush them all at once -- after that
                    // we write each chunk through immediately with no added
                    // delay.
                    pending.add(chunk)
                    pendingBytes += chunk.size
                    if (pendingBytes < JITTER_BUFFER_BYTES) continue
                    primed = true
                    isPlaying = true
                    for (buffered in pending) {
                        track.write(buffered, 0, buffered.size)
                    }
                    pending.clear()
                    continue
                }
                isPlaying = true
                track.write(chunk, 0, chunk.size)
            }
        }
    }

    /** Enqueue one base64-decoded PCM16 chunk from the server. */
    fun enqueue(pcm: ByteArray) {
        queue.trySend(pcm)
    }

    /** Call once the queue has drained and no more audio is expected for this utterance. */
    fun markIdle() {
        isPlaying = false
    }

    fun stop() {
        job?.cancel()
        job = null
        audioTrack?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
                // already stopped
            }
            it.release()
        }
        audioTrack = null
        isPlaying = false
    }
}
