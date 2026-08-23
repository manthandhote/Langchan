package com.rt.livetranslate.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rt.livetranslate.core.ConnectionState
import com.rt.livetranslate.core.EchoMode
import com.rt.livetranslate.core.Languages
import com.rt.livetranslate.core.OutputRoute
import com.rt.livetranslate.core.SessionUiState
import com.rt.livetranslate.ui.theme.AmberReconnecting
import com.rt.livetranslate.ui.theme.GreenListening
import com.rt.livetranslate.ui.theme.RedError

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: SessionUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onLanguageSelected: (String) -> Unit,
    onRouteSelected: (OutputRoute) -> Unit,
) {
    var showLanguagePicker by remember { mutableStateOf(false) }
    val isActive = state.connectionState != ConnectionState.IDLE

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("LiveTranslate") })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ConnectionStatusChip(state.connectionState, state.errorMessage)

            Spacer(Modifier.height(12.dp))

            LanguageSelector(
                targetLanguageCode = state.targetLanguageCode,
                onClick = { showLanguagePicker = true },
            )

            Spacer(Modifier.height(16.dp))

            OutputRouteSelector(
                selected = state.outputRoute,
                onSelected = onRouteSelected,
            )

            Spacer(Modifier.height(24.dp))

            StartStopButton(isActive = isActive, onStart = onStart, onStop = onStop)

            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EchoIndicator(state.echoMode, state.usingSpeaker)
                LatencyIndicator(state.lastLatencyMs)
            }

            Spacer(Modifier.height(20.dp))

            TranscriptPanes(
                sourceTranscript = state.sourceTranscript,
                detectedLanguage = state.detectedSourceLanguage,
                translatedTranscript = state.translatedTranscript,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    if (showLanguagePicker) {
        LanguagePickerDialog(
            currentCode = state.targetLanguageCode,
            onSelect = {
                onLanguageSelected(it.code)
                showLanguagePicker = false
            },
            onDismiss = { showLanguagePicker = false },
        )
    }
}

@Composable
private fun ConnectionStatusChip(connectionState: ConnectionState, errorMessage: String?) {
    val (label, color) = when (connectionState) {
        ConnectionState.IDLE -> "Idle" to MaterialTheme.colorScheme.onSurfaceVariant
        ConnectionState.CONNECTING -> "Connecting…" to AmberReconnecting
        ConnectionState.LISTENING -> "Listening" to GreenListening
        ConnectionState.RECONNECTING -> "Reconnecting…" to AmberReconnecting
        ConnectionState.ERROR -> (errorMessage ?: "Error") to RedError
    }
    Surface(shape = CircleShape, color = color.copy(alpha = 0.15f)) {
        Text(
            text = label,
            color = color,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageSelector(targetLanguageCode: String, onClick: () -> Unit) {
    val language = Languages.byCode(targetLanguageCode)
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Language, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Translate into", style = MaterialTheme.typography.labelMedium)
            }
            Text(language.displayName, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutputRouteSelector(selected: OutputRoute, onSelected: (OutputRoute) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutputRoute.entries.forEach { route ->
            FilterChip(
                selected = selected == route,
                onClick = { onSelected(route) },
                label = { Text(route.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
        }
    }
}

@Composable
private fun StartStopButton(isActive: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    Button(
        onClick = { if (isActive) onStop() else onStart() },
        modifier = Modifier.size(120.dp),
        shape = CircleShape,
    ) {
        Icon(
            imageVector = if (isActive) Icons.Filled.MicOff else Icons.Filled.Mic,
            contentDescription = if (isActive) "Stop" else "Start",
            modifier = Modifier.size(48.dp),
        )
    }
}

@Composable
private fun EchoIndicator(echoMode: EchoMode?, usingSpeaker: Boolean) {
    if (!usingSpeaker || echoMode == null) return
    val label = when (echoMode) {
        EchoMode.HARDWARE_AEC -> "Hardware echo cancel active"
        EchoMode.HALF_DUPLEX_GATE -> "Fallback: mic gated during playback"
        EchoMode.NONE_HEADPHONES -> "Headphones"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun LatencyIndicator(latencyMs: Long?) {
    val text = if (latencyMs != null) "First audio: ${latencyMs}ms" else "First audio: —"
    Text(text, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun TranscriptPanes(
    sourceTranscript: String,
    detectedLanguage: String?,
    translatedTranscript: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(
                modifier = Modifier
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Source" + (detectedLanguage?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(sourceTranscript.ifBlank { "…" }, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Card(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Column(
                modifier = Modifier
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("Translated", style = MaterialTheme.typography.labelMedium)
                Text(translatedTranscript.ifBlank { "…" }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
