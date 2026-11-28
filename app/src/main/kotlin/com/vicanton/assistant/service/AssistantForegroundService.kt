package com.vicanton.assistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.ui.AssistantLockActivity
import java.text.Normalizer
import java.util.Locale

class AssistantForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isDestroyed = false

    private val restartListenerRunnable = Runnable {
        if (!isDestroyed) {
            startWakeWordListening()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_WAKE
        val app = applicationContext as? ViCantonApp

        when (action) {
            ACTION_STOP_WAKE -> {
                stopWakeWordListening()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_OPEN_LOCK_ASSISTANT -> {
                startForeground(NOTIFICATION_ID, buildForegroundNotification("Trợ lý đang mở trên màn hình khóa"))
                launchLockAssistant(autoListen = true)
                return START_STICKY
            }

            ACTION_ANSWER_CALL -> {
                startForeground(NOTIFICATION_ID, buildForegroundNotification("Đang xử lý bắt máy..."))
                val res = app?.commandRouter?.answerIncomingCall()
                if (res is CommandResult.Executed && app.prefs.autoSpeakAi.value) {
                    app.ttsEngine.speakAssistant(res.spokenFeedback)
                }
                if (app?.prefs?.wakeWordEnabled?.value == true) {
                    scheduleRestart(1500L)
                }
                return START_STICKY
            }

            else -> {
                startForeground(NOTIFICATION_ID, buildForegroundNotification("Đang lắng nghe từ khóa đánh thức"))
                if (app?.prefs?.wakeWordEnabled?.value == true) {
                    startWakeWordListening()
                }
                return START_STICKY
            }
        }
    }

    private fun startWakeWordListening() {
        if (isDestroyed) return
        val app = applicationContext as? ViCantonApp ?: return
        if (!app.prefs.wakeWordEnabled.value) return

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            scheduleRestart(5000L)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            scheduleRestart(5000L)
            return
        }

        releaseRecognizer()

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
            }

            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListening = false
            }

            override fun onError(error: Int) {
                isListening = false
                val delay = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 600L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1200L
                    else -> 2000L
                }
                scheduleRestart(delay)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                
