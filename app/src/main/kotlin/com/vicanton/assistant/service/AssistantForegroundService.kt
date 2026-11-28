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
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val heard = matches.firstOrNull()?.trim().orEmpty()
                if (heard.isNotEmpty()) {
                    handleHeardPhrase(heard)
                }
                scheduleRestart(600L)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_PARTIAL_RECOGNITION)package com.vicanton.assistant.service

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
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val heard = matches.firstOrNull()?.trim().orEmpty()
                if (heard.isNotEmpty()) {
                    handleHeardPhrase(heard)
                }
                scheduleRestart(600L)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_PARTIAL_RECOGNITION).orEmpty()
                val heard = partials.firstOrNull()?.trim().orEmpty()
                if (heard.isNotEmpty() && matchesWakeWord(heard)) {
                    releaseRecognizer()
                    handleHeardPhrase(heard)
                    scheduleRestart(1200L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer = recognizer
        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            scheduleRestart(2000L)
        }
    }

    private fun handleHeardPhrase(phrase: String) {
        val app = applicationContext as? ViCantonApp ?: return
        val normPhrase = normalize(phrase)

        if (app.commandRouter.isAnswerCallCommand(phrase)) {
            val res = app.commandRouter.answerIncomingCall()
            if (res is CommandResult.Executed && app.prefs.autoSpeakAi.value) {
                app.ttsEngine.speakAssistant(res.spokenFeedback)
            }
            return
        }

        val wakeRaw = app.prefs.wakeWord.value.trim().ifEmpty { "trợ lý" }
        val wakeNorm = normalize(wakeRaw)
        if (normPhrase.contains(wakeNorm) || normPhrase.contains("tro ly")) {
            app.ttsEngine.stop()
            launchLockAssistant(autoListen = true)
        }
    }

    private fun matchesWakeWord(phrase: String): Boolean {
        val app = applicationContext as? ViCantonApp ?: return false
        val wakeNorm = normalize(app.prefs.wakeWord.value.trim().ifEmpty { "trợ lý" })
        val norm = normalize(phrase)
        return norm.contains(wakeNorm) || norm.contains("tro ly")
    }

    private fun launchLockAssistant(autoListen: Boolean) {
        val intent = Intent(this, AssistantLockActivity::class.java).apply {
            putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, autoListen)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun stopWakeWordListening() {
        mainHandler.removeCallbacks(restartListenerRunnable)
        releaseRecognizer()
        isListening = false
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isDestroyed) return
        mainHandler.removeCallbacks(restartListenerRunnable)
        mainHandler.postDelayed(restartListenerRunnable, delayMs)
    }

    private fun releaseRecognizer() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ViCanton Wake Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Duy trì lắng nghe từ khóa đánh thức và điều khiển cuộc gọi"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(contentText: String): Notification {
        val openIntent = Intent(this, AssistantLockActivity::class.java).apply {
            putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ViCanton Assistant")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isDestroyed = true
        stopWakeWordListening()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "vicanton_wake_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START_WAKE = "com.vicanton.assistant.action.START_WAKE"
        const val ACTION_STOP_WAKE = "com.vicanton.assistant.action.STOP_WAKE"
        const val ACTION_OPEN_LOCK_ASSISTANT = "com.vicanton.assistant.action.OPEN_LOCK_ASSISTANT"
        const val ACTION_ANSWER_CALL = "com.vicanton.assistant.action.ANSWER_CALL"
    }
}
                    .orEmpty()
                val heard = partials.firstOrNull()?.trim().orEmpty()
                if (heard.isNotEmpty() && matchesWakeWord(heard)) {
                    releaseRecognizer()
                    handleHeardPhrase(heard)
                    scheduleRestart(1200L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer = recognizer
        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            isListening = false
            scheduleRestart(2000L)
        }
    }

    private fun handleHeardPhrase(phrase: String) {
        val app = applicationContext as? ViCantonApp ?: return
        val normPhrase = normalize(phrase)

        if (app.commandRouter.isAnswerCallCommand(phrase)) {
            val res = app.commandRouter.answerIncomingCall()
            if (res is CommandResult.Executed && app.prefs.autoSpeakAi.value) {
                app.ttsEngine.speakAssistant(res.spokenFeedback)
            }
            return
        }

        val wakeRaw = app.prefs.wakeWord.value.trim().ifEmpty { "trợ lý" }
        val wakeNorm = normalize(wakeRaw)
        if (normPhrase.contains(wakeNorm) || normPhrase.contains("tro ly")) {
            app.ttsEngine.stop()
            launchLockAssistant(autoListen = true)
        }
    }

    private fun matchesWakeWord(phrase: String): Boolean {
        val app = applicationContext as? ViCantonApp ?: return false
        val wakeNorm = normalize(app.prefs.wakeWord.value.trim().ifEmpty { "trợ lý" })
        val norm = normalize(phrase)
        return norm.contains(wakeNorm) || norm.contains("tro ly")
    }

    private fun launchLockAssistant(autoListen: Boolean) {
        val intent = Intent(this, AssistantLockActivity::class.java).apply {
            putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, autoListen)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun stopWakeWordListening() {
        mainHandler.removeCallbacks(restartListenerRunnable)
        releaseRecognizer()
        isListening = false
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isDestroyed) return
        mainHandler.removeCallbacks(restartListenerRunnable)
        mainHandler.postDelayed(restartListenerRunnable, delayMs)
    }

    private fun releaseRecognizer() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ViCanton Wake Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Duy trì lắng nghe từ khóa đánh thức và điều khiển cuộc gọi"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(contentText: String): Notification {
        val openIntent = Intent(this, AssistantLockActivity::class.java).apply {
            putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ViCanton Assistant")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isDestroyed = true
        stopWakeWordListening()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "vicanton_wake_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START_WAKE = "com.vicanton.assistant.action.START_WAKE"
        const val ACTION_STOP_WAKE = "com.vicanton.assistant.action.STOP_WAKE"
        const val ACTION_OPEN_LOCK_ASSISTANT = "com.vicanton.assistant.action.OPEN_LOCK_ASSISTANT"
        const val ACTION_ANSWER_CALL = "com.vicanton.assistant.action.ANSWER_CALL"
    }
}
