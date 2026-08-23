package com.rt.livetranslate.network

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Wire types for the Gemini Live API `BidiGenerateContentConstrained` WebSocket
 * protocol, scoped to the live-translate preview model.
 *
 * This is a preview API and Google has reshaped it before. If messages stop
 * parsing, re-check field names against
 * https://ai.google.dev/gemini-api/docs/live-api/live-translate and
 * https://ai.google.dev/api/live before assuming the client logic is wrong.
 * [ServerMessage] uses `ignoreUnknownKeys` so additive changes upstream won't
 * break parsing.
 */

// ---- Outgoing: setup ----

@Serializable
data class SetupEnvelope(val setup: Setup)

@Serializable
data class Setup(
    val model: String,
    val generationConfig: GenerationConfig,
    val inputAudioTranscription: JsonObject = JsonObject(emptyMap()),
    val outputAudioTranscription: JsonObject = JsonObject(emptyMap()),
    val sessionResumption: SessionResumptionConfig? = null,
)

@Serializable
data class GenerationConfig(
    val responseModalities: List<String> = listOf("AUDIO"),
    val translationConfig: TranslationConfig,
)

@Serializable
data class TranslationConfig(
    val targetLanguageCode: String,
    val echoTargetLanguage: Boolean = false,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SessionResumptionConfig(
    // Omitted (not sent as a literal `null`) when there's no handle yet,
    // so a fresh session sends `"sessionResumption": {}` to opt in to
    // resumption tracking without implying a handle to resume from.
    @EncodeDefault(EncodeDefault.Mode.NEVER) val handle: String? = null,
)

// ---- Outgoing: realtime audio input ----

@Serializable
data class RealtimeInputEnvelope(val realtimeInput: RealtimeInput)

@Serializable
data class RealtimeInput(val audio: AudioChunk)

@Serializable
data class AudioChunk(
    val data: String, // base64-encoded PCM16LE
    val mimeType: String = "audio/pcm;rate=16000",
)

// ---- Incoming: server messages ----

@Serializable
data class ServerMessage(
    val setupComplete: JsonObject? = null,
    val serverContent: ServerContent? = null,
    val goAway: GoAway? = null,
    val sessionResumptionUpdate: SessionResumptionUpdate? = null,
)

@Serializable
data class ServerContent(
    val modelTurn: ModelTurn? = null,
    val inputTranscription: Transcription? = null,
    val outputTranscription: Transcription? = null,
    val interrupted: Boolean? = null,
    val turnComplete: Boolean? = null,
)

@Serializable
data class ModelTurn(val parts: List<Part> = emptyList())

@Serializable
data class Part(val inlineData: InlineData? = null)

@Serializable
data class InlineData(
    val mimeType: String = "",
    val data: String = "", // base64-encoded PCM16LE
)

@Serializable
data class Transcription(
    val text: String? = null,
    val languageCode: String? = null,
    val finished: Boolean? = null,
)

@Serializable
data class GoAway(
    @SerialName("timeLeft") val timeLeft: String? = null,
)

@Serializable
data class SessionResumptionUpdate(
    val handle: String? = null,
    val resumable: Boolean? = null,
)
