package com.rt.livetranslate

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.rt.livetranslate.ui.MainScreen
import com.rt.livetranslate.ui.TranslationViewModel
import com.rt.livetranslate.ui.theme.LiveTranslateTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TranslationViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LiveTranslateTheme {
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { /* Engine checks RECORD_AUDIO itself and surfaces ERROR state if denied. */ }

                LaunchedEffect(Unit) {
                    val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        permissions += Manifest.permission.POST_NOTIFICATIONS
                    }
                    permissionLauncher.launch(permissions.toTypedArray())
                }

                val state by viewModel.uiState.collectAsState()

                MainScreen(
                    state = state,
                    onStart = { viewModel.startSession(state.targetLanguageCode, state.outputRoute) },
                    onStop = { viewModel.stopSession() },
                    onLanguageSelected = { viewModel.setTargetLanguage(it) },
                    onRouteSelected = { viewModel.setOutputRoute(it) },
                )
            }
        }
    }
}
