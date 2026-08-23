package com.rt.livetranslate.network

import android.util.Base64
import android.util.Log
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

private const val TAG = "GeminiLiveClient"

// v1beta per the task spec's ephemeral-token flow. If auth starts failing,
// the first thing to try is switching this to v1alpha -- see worker/README.md.
private const val WS_HOST =
    "wss://generativelanguage.googleapis.com/ws/" +
        "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained"

interface GeminiLiveListener {
    fun onOpen()
    fun onSetupComplete()
    fun onServerContent(content: ServerContent)
    fun onGoAway(timeLeft: String?)
    fun onSessionResumptionUpdate(handle: String?)
    fun onClosed(code: Int, reason: String)
    fun onFailure(t: Throwable)
}

/**
 * Thin OkHttp WebSocket wrapper around the raw BidiGenerateContentConstrained
 * protocol. Owns nothing about audio devices -- callers push PCM chunks in
 * and get parsed [ServerContent] events back.
 */
class GeminiLiveClient(
    private val httpClient: OkHttpClient,
    private val model: String,
    private val listener: GeminiLiveListener,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var webSocket: WebSocket? = null
    @Volatile private var setupSent = false

    fun connect(
        ephemeralToken: String,
        targetLanguageCode: String,
        echoTargetLanguage: Boolean,
        resumptionHandle: String? = null,
    ) {
        val url = "$WS_HOST?access_token=$ephemeralToken"
        val request = Request.Builder().url(url).build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "WebSocket open")
                listener.onOpen()
                sendSetup(webSocket, targetLanguageCode, echoTargetLanguage, resumptionHandle)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                handleServerMessage(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket closed: $code $reason")
                setupSent = false
                listener.onClosed(code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WebSocket failure", t)
                setupSent = false
                listener.onFailure(t)
            }
        })
    }

    private fun sendSetup(
        webSocket: WebSocket,
        targetLanguageCode: String,
        echoTargetLanguage: Boolean,
        resumptionHandle: String?,
    ) {
        val setup = Setup(
            model = model,
            generationConfig = GenerationConfig(
                responseModalities = listOf("AUDIO"),
                translationConfig = TranslationConfig(
                    targetLanguageCode = targetLanguageCode,
                    echoTargetLanguage = echoTargetLanguage,
                ),
            ),
            sessionResumption = SessionResumptionConfig(handle = resumptionHandle),
        )
        val envelope = SetupEnvelope(setup)
        webSocket.send(json.encodeToString(SetupEnvelope.serializer(), envelope))
        setupSent = true
    }

    /** Sends one ~100ms PCM16LE chunk. No-op if the setup handshake hasn't completed yet. */
    fun sendAudioChunk(pcm: ByteArray) {
        val ws = webSocket ?: return
        if (!setupSent) return
        val b64 = Base64.encodeToString(pcm, Base64.NO_WRAP)
        val envelope = RealtimeInputEnvelope(RealtimeInput(AudioChunk(data = b64)))
        ws.send(json.encodeToString(RealtimeInputEnvelope.serializer(), envelope))
    }

    private fun handleServerMessage(text: String) {
        val message = try {
            json.decodeFromString(ServerMessage.serializer(), text)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse server message: ${e.message}")
            return
        }

        message.setupComplete?.let { listener.onSetupComplete() }
        message.serverContent?.let { listener.onServerContent(it) }
        message.goAway?.let { listener.onGoAway(it.timeLeft) }
        message.sessionResumptionUpdate?.let { listener.onSessionResumptionUpdate(it.handle) }
    }

    fun close() {
        webSocket?.close(1000, "client closing")
        webSocket = null
        setupSent = false
    }
}
