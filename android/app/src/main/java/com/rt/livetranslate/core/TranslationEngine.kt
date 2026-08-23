package com.rt.livetranslate.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.util.Base64
import androidx.core.content.ContextCompat
import com.rt.livetranslate.audio.AudioCapture
import com.rt.livetranslate.audio.AudioPlayback
import com.rt.livetranslate.audio.AudioRouteManager
import com.rt.livetranslate.audio.EchoCancellationManager
import com.rt.livetranslate.network.GeminiLiveClient
import com.rt.livetranslate.network.GeminiLiveListener
import com.rt.livetranslate.network.ServerContent
import com.rt.livetranslate.network.TokenClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.pow

private const val MODEL = "models/gemini-3.5-live-translate-preview"
private const val HALF_DUPLEX_HANGOVER_MS = 150L
private const val PLAYBACK_IDLE_TIMEOUT_MS = 400L
private const val MAX_BACKOFF_MS = 16_000L

/**
 * Owns the whole live-translate session: token fetch, WebSocket, audio
 * capture/playback, echo handling, and reconnect. Runs for as long as the
 * foreground service is alive; the Compose UI only observes [state] and
 * calls [start]/[stop]/[setTargetLanguage]/[setOutputRoute].
 */
class TranslationEngine(
    private val appContext: Context,
    tokenBrokerUrl: String,
) {
    private val httpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val tokenClient = TokenClient(tokenBrokerUrl, httpClient)
    private val routeManager = AudioRouteManager(appContext)
    private val echoManager = EchoCancellationManager()

    private var scope: CoroutineScope? = null
    private var liveClient: GeminiLiveClient? = null
    private var audioCapture: AudioCapture? = null
    private var audioPlayback: AudioPlayback? = null

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private var sessionRequested = false
    private var reconnectAttempt = 0
    private var resumptionHandle: String? = null
    private var halfDuplexGateEnabled = false
    @Volatile private var micMuted = false
    private var playbackIdleJob: Job? = null
    private var utteranceStartAtMs: Long? = null

    fun start(targetLanguageCode: String, outputRoute: OutputRoute) {
        if (sessionRequested) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _state.value = _state.value.copy(
                connectionState = ConnectionState.ERROR,
                errorMessage = "Microphone permission not granted",
            )
            return
        }

        sessionRequested = true
        reconnectAttempt = 0
        resumptionHandle = null
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = newScope

        _state.value = _state.value.copy(
            connectionState = ConnectionState.CONNECTING,
            errorMessage = null,
            targetLanguageCode = targetLanguageCode,
            outputRoute = outputRoute,
            sourceTranscript = "",
            translatedTranscript = "",
            detectedSourceLanguage = null,
            lastLatencyMs = null,
        )

        val usingSpeaker = routeManager.applyRoute(outputRoute)
        _state.value = _state.value.copy(usingSpeaker = usingSpeaker)
        try {
            setupAudioPipeline(newScope, usingSpeaker)
        } catch (e: IllegalStateException) {
            // AudioRecord/AudioTrack failed to initialize (e.g. device in
            // use by another app). Surface it instead of crashing the
            // foreground service.
            sessionRequested = false
            newScope.cancel()
            scope = null
            _state.value = _state.value.copy(
                connectionState = ConnectionState.ERROR,
                errorMessage = e.message ?: "Audio device unavailable",
            )
            return
        }
        connect(newScope)
    }

    fun stop() {
        sessionRequested = false
        scope?.cancel()
        scope = null
        playbackIdleJob = null
        utteranceStartAtMs = null
        liveClient?.close()
        liveClient = null
        audioCapture?.stop()
        audioCapture = null
        audioPlayback?.stop()
        audioPlayback = null
        echoManager.release()
        routeManager.reset()
        _state.value = _state.value.copy(
            connectionState = ConnectionState.IDLE,
            echoMode = null,
        )
    }

    fun setTargetLanguage(code: String) {
        _state.value = _state.value.copy(targetLanguageCode = code)
        if (sessionRequested) restart()
    }

    fun setOutputRoute(route: OutputRoute) {
        _state.value = _state.value.copy(outputRoute = route)
        if (sessionRequested) restart()
    }

    private fun restart() {
        val target = _state.value.targetLanguageCode
        val route = _state.value.outputRoute
        stop()
        start(target, route)
    }

    private fun setupAudioPipeline(currentScope: CoroutineScope, usingSpeaker: Boolean) {
        val playbackUsage = if (usingSpeaker) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_MEDIA
        }
        val playback = AudioPlayback(playbackUsage) { isPlaying -> onPlaybackStateChanged(isPlaying) }
        playback.start(currentScope)
        audioPlayback = playback

        val captureSource = if (usingSpeaker) {
            AudioCapture.SOURCE_SPEAKER
        } else {
            AudioCapture.SOURCE_HEADPHONES
        }
        val capture = AudioCapture(captureSource) { chunk -> onAudioChunk(chunk) }
        capture.start(currentScope)
        audioCapture = capture

        if (usingSpeaker) {
            capture.audioSessionId?.let { echoManager.attach(it) }
            halfDuplexGateEnabled = !echoManager.hardwareAecActive
            _state.value = _state.value.copy(
                echoMode = if (echoManager.hardwareAecActive) EchoMode.HARDWARE_AEC else EchoMode.HALF_DUPLEX_GATE,
            )
        } else {
            halfDuplexGateEnabled = false
            micMuted = false
            _state.value = _state.value.copy(echoMode = EchoMode.NONE_HEADPHONES)
        }
    }

    private fun onPlaybackStateChanged(isPlaying: Boolean) {
        if (!halfDuplexGateEnabled) return
        if (isPlaying) {
            micMuted = true
            return
        }
        // Hangover: keep the gate shut briefly after playback stops so the
        // tail of our own translated audio doesn't leak back into the mic.
        scope?.launch {
            delay(HALF_DUPLEX_HANGOVER_MS)
            if (audioPlayback?.isPlaying != true) micMuted = false
        }
    }

    private fun onAudioChunk(chunk: ByteArray) {
        if (micMuted) return
        if (utteranceStartAtMs == null) utteranceStartAtMs = System.currentTimeMillis()
        liveClient?.sendAudioChunk(chunk)
    }

    private fun connect(currentScope: CoroutineScope) {
        currentScope.launch {
            _state.value = _state.value.copy(
                connectionState = if (reconnectAttempt == 0) ConnectionState.CONNECTING else ConnectionState.RECONNECTING,
            )

            val tokenResponse = try {
                tokenClient.fetchToken()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    connectionState = ConnectionState.ERROR,
                    errorMessage = e.message ?: "Token fetch failed",
                )
                reconnect(currentScope)
                return@launch
            }

            val client = GeminiLiveClient(
                httpClient = httpClient,
                model = MODEL,
                listener = object : GeminiLiveListener {
                    override fun onOpen() {
                        reconnectAttempt = 0
                    }

                    override fun onSetupComplete() {
                        _state.value = _state.value.copy(connectionState = ConnectionState.LISTENING)
                    }

                    override fun onServerContent(content: ServerContent) {
                        handleServerContent(content)
                    }

                    override fun onGoAway(timeLeft: String?) {
                        // Server is about to drop the connection; reconnect
                        // proactively with a fresh single-use token rather
                        // than waiting for the close.
                        currentScope.launch { reconnect(currentScope) }
                    }

                    override fun onSessionResumptionUpdate(handle: String?) {
                        if (handle != null) resumptionHandle = handle
                    }

                    override fun onClosed(code: Int, reason: String) {
                        if (sessionRequested) currentScope.launch { reconnect(currentScope) }
                    }

                    override fun onFailure(t: Throwable) {
                        if (sessionRequested) currentScope.launch { reconnect(currentScope) }
                    }
                },
            )
            liveClient = client
            client.connect(
                ephemeralToken = tokenResponse.token,
                targetLanguageCode = _state.value.targetLanguageCode,
                echoTargetLanguage = false,
                resumptionHandle = resumptionHandle,
            )
        }
    }

    private suspend fun reconnect(currentScope: CoroutineScope) {
        if (!sessionRequested) return
        liveClient?.close()
        liveClient = null
        reconnectAttempt++
        val backoffMs = min(MAX_BACKOFF_MS, 1000L * 2.0.pow(reconnectAttempt - 1).toLong())
        _state.value = _state.value.copy(connectionState = ConnectionState.RECONNECTING)
        delay(backoffMs)
        if (sessionRequested) connect(currentScope)
    }

    private fun handleServerContent(content: ServerContent) {
        content.inputTranscription?.text?.let { text ->
            _state.value = _state.value.copy(
                sourceTranscript = _state.value.sourceTranscript + text,
                detectedSourceLanguage = content.inputTranscription.languageCode
                    ?: _state.value.detectedSourceLanguage,
            )
        }
        content.outputTranscription?.text?.let { text ->
            _state.value = _state.value.copy(translatedTranscript = _state.value.translatedTranscript + text)
        }

        val parts = content.modelTurn?.parts.orEmpty()
        for (part in parts) {
            val inline = part.inlineData ?: continue
            if (!inline.mimeType.startsWith("audio/")) continue
            val pcm = Base64.decode(inline.data, Base64.NO_WRAP)

            utteranceStartAtMs?.let { start ->
                _state.value = _state.value.copy(lastLatencyMs = System.currentTimeMillis() - start)
                utteranceStartAtMs = null
            }

            audioPlayback?.enqueue(pcm)
            schedulePlaybackIdle()
        }

        if (content.turnComplete == true) {
            playbackIdleJob?.cancel()
            audioPlayback?.markIdle()
        }
    }

    private fun schedulePlaybackIdle() {
        playbackIdleJob?.cancel()
        playbackIdleJob = scope?.launch {
            delay(PLAYBACK_IDLE_TIMEOUT_MS)
            audioPlayback?.markIdle()
        }
    }
}
