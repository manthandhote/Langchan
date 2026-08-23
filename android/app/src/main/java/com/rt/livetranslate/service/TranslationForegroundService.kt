package com.rt.livetranslate.service

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rt.livetranslate.LiveTranslateApp
import com.rt.livetranslate.MainActivity
import com.rt.livetranslate.R
import com.rt.livetranslate.core.Languages
import com.rt.livetranslate.core.OutputRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach

private const val NOTIFICATION_ID = 1001
const val ACTION_START = "com.rt.livetranslate.action.START"
const val ACTION_STOP = "com.rt.livetranslate.action.STOP"
const val EXTRA_TARGET_LANGUAGE = "target_language"
const val EXTRA_OUTPUT_ROUTE = "output_route"

/**
 * Keeps the [com.rt.livetranslate.core.TranslationEngine] session alive
 * while the app is backgrounded or the screen is off. The engine itself
 * lives on the Application singleton so the Activity's ViewModel can
 * observe it directly without binding to this service.
 */
class TranslationForegroundService : Service() {

    private val engine by lazy { (application as LiveTranslateApp).translationEngine }
    private var scope: CoroutineScope? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                engine.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val targetLanguage = intent?.getStringExtra(EXTRA_TARGET_LANGUAGE) ?: "es"
                val route = intent?.getStringExtra(EXTRA_OUTPUT_ROUTE)
                    ?.let { OutputRoute.valueOf(it) } ?: OutputRoute.AUTO

                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    // Starting a microphone-typed foreground service without
                    // RECORD_AUDIO throws on modern Android. Surface the
                    // error through the engine's state instead and bail.
                    engine.start(targetLanguage, route)
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForeground(NOTIFICATION_ID, buildNotification(targetLanguage))
                engine.start(targetLanguage, route)
                observeStateForNotificationUpdates()
            }
        }
        return START_NOT_STICKY
    }

    private fun observeStateForNotificationUpdates() {
        scope?.cancel()
        val newScope = CoroutineScope(Job() + Dispatchers.Main.immediate)
        scope = newScope
        engine.state
            .map { it.targetLanguageCode }
            .distinctUntilChanged()
            .onEach { code ->
                val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
                manager.notify(NOTIFICATION_ID, buildNotification(code))
            }
            .launchIn(newScope)
    }

    private fun buildNotification(targetLanguageCode: String): Notification {
        val languageName = Languages.byCode(targetLanguageCode).displayName
        val openAppIntent = Intent(this, MainActivity::class.java)
        val contentIntent = android.app.PendingIntent.getActivity(
            this, 0, openAppIntent,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, LiveTranslateApp.NOTIFICATION_CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text_listening, languageName))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope?.cancel()
        scope = null
    }
}
