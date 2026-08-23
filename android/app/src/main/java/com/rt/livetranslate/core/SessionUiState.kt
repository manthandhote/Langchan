package com.rt.livetranslate.core

enum class ConnectionState {
    IDLE,
    CONNECTING,
    LISTENING,
    RECONNECTING,
    ERROR,
}

enum class OutputRoute {
    AUTO,
    SPEAKER,
    EARPIECE,
}

enum class EchoMode {
    HARDWARE_AEC,
    HALF_DUPLEX_GATE,
    NONE_HEADPHONES,
}

data class TranscriptLine(
    val text: String,
    val languageCode: String?,
    val isFinal: Boolean,
)

data class SessionUiState(
    val connectionState: ConnectionState = ConnectionState.IDLE,
    val errorMessage: String? = null,
    val targetLanguageCode: String = "es",
    val outputRoute: OutputRoute = OutputRoute.AUTO,
    val usingSpeaker: Boolean = false,
    val echoMode: EchoMode? = null,
    val sourceTranscript: String = "",
    val detectedSourceLanguage: String? = null,
    val translatedTranscript: String = "",
    val lastLatencyMs: Long? = null,
)
