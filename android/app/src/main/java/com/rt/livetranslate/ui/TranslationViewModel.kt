package com.rt.livetranslate.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rt.livetranslate.LiveTranslateApp
import com.rt.livetranslate.core.OutputRoute
import com.rt.livetranslate.core.SessionUiState
import com.rt.livetranslate.service.ACTION_START
import com.rt.livetranslate.service.ACTION_STOP
import com.rt.livetranslate.service.EXTRA_OUTPUT_ROUTE
import com.rt.livetranslate.service.EXTRA_TARGET_LANGUAGE
import com.rt.livetranslate.service.TranslationForegroundService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class TranslationViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = (application as LiveTranslateApp).translationEngine

    val uiState: StateFlow<SessionUiState> = engine.state.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = engine.state.value,
    )

    fun startSession(targetLanguageCode: String, outputRoute: OutputRoute) {
        val context = getApplication<Application>()
        val intent = Intent(context, TranslationForegroundService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_TARGET_LANGUAGE, targetLanguageCode)
            putExtra(EXTRA_OUTPUT_ROUTE, outputRoute.name)
        }
        context.startForegroundService(intent)
    }

    fun stopSession() {
        val context = getApplication<Application>()
        val intent = Intent(context, TranslationForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        context.startService(intent)
    }

    fun setTargetLanguage(code: String) {
        engine.setTargetLanguage(code)
    }

    fun setOutputRoute(route: OutputRoute) {
        engine.setOutputRoute(route)
    }
}
