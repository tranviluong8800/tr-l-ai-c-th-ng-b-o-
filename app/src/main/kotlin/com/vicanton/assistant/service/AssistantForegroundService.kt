package com.vicanton.assistant.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.AudioPlaybackGuard
import com.vicanton.assistant.ui.AssistantLockActivity
import com.vicanton.assistant.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.util.Locale

class AssistantForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var audioPlaybackGuard: AudioPlaybackGuard

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListeningLoopActive = false
    private var isPausedForTts = false
    private var isListeningForCall = false

    private val mediaPollRunnable = object : Runnable {
        override fun run() {
            if (isListeningLoopActive) {
                if (shouldListen()) {
                    if (speechRecognizer == null) scheduleRestart(250L)
                } else {
                    stopRecognizerSafely()
                }
            }
            mainHandler.postDelayed(this, 1_500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioPlaybackGuard = AudioPlaybackGuard(this)
        val app = ViCantonApp.instance
        app.onTtsSpeakingChanged = { speaking ->
            isPausedForTts = speaking
            if (speaking) {
                stopRecognizerSafely()
            } else if (shouldListen()) {
                scheduleRestart(450L)
            }
        }

        mainHandler.post(mediaPollRunnable)

        scope.launch {
            app.prefs.wakeWordEnabled.collect { enabled ->
                if (enabled || isListeningForCall) {
                    startWakeLoop()
                } else {
                    stopWakeLoop()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompact()
        when (intent?.action) {
            ACTION_LISTEN_FOR_CALL -> {
                isListeningForCall = true
                startWakeLoop()
                mainHandler.postDelayed({
                    isListeningForCall = false
                    if (!ViCantonApp.instance.prefs.wakeWordEnabled.value) {
                        stopWakeLoop()
                    }
                }, 20_000L)
            }
            ACTION_RESUME_AFTER_INTERACTION -> {
                isPausedForTts = false
                if (shouldListen()) scheduleRestart(300L)
            }
            ACTION_PAUSE_FOR_INTERACTION -> {
                isPausedForTts = true
                stopRecognizerSafely()
            }
            else -> {
                if (shouldListen()) startWakeLoop()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        stopRecognizerSafely()
        ViCantonApp.instance.onTtsSpeakingChanged = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompact() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif: Notification = NotificationCompat.Builder(this, ViCantonApp.CHANNEL_FG_ID)
            .setContentTitle("ViCanton Assistant đang chạy nền")
            .setContentText("Sẵn sàng đọc thông báo & nghe từ khóa đánh thức")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            startForeground(1001, notif, type)
        } else {
            startForeground(1001, notif)
        }
    }

    private fun shouldListen(): Boolean {
        val enabled = ViCantonApp.instance.prefs.wakeWordEnabled.value || isListeningForCall
        val blockedByMedia = !isListeningForCall && audioPlaybackGuard.isExternalMusicPlaying()
        return enabled &&
            !isPausedForTts &&
            !blockedByMedia &&
            SpeechRecognizer.isRecognitionAvailable(this)
    }

    private fun startWakeLoop() {
        isListeningLoopActive = true
        scheduleRestart(150L)
    }

    private fun stopWakeLoop() {
        isListeningLoopActive = false
        mainHandler.removeCallbacks(mediaPollRunnable)
        stopRecognizerSafely()
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.postDelayed({
            if (!isListeningLoopActive || !shouldListen()) return@postDelayed
            beginSingleRecognitionSession()
        }, delayMs)
    }

    private fun beginSingleRecognitionSession() {
        stopRecognizerSafely()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (isListeningLoopActive && !isPausedForTts) {
                    val retryDelay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 350L
                        else -> 700L
                    }
                    scheduleRestart(retryDelay)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val heard = matches?.firstOrNull()?.trim().orEmpty()
                if (heard.isNotEmpty()) {
                    handleHeardSpeech(heard)
                }
                if (isListeningLoopActive && !isPausedForTts) {
                    scheduleRestart(350L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            recognizer.startListening(intent)
        } catch (_: Exception) {
            scheduleRestart(800L)
        }
    }

    private fun handleHeardSpeech(heard: String) {
        val app = ViCantonApp.instance
        if (isListeningForCall && app.commandRouter.isAnswerCallCommand(heard)) {
            isListeningForCall = false
            app.commandRouter.acceptIncomingCall()
            return
        }

        val wakeWord = app.prefs.wakeWord.value.trim().lowercase(Locale("vi", "VN"))
        val lowerHeard = heard.lowercase(Locale("vi", "VN"))
        val afterIndex = matchesWakeWordStrict(lowerHeard, wakeWord)

        if (afterIndex >= 0) {
            val trailingCommand = lowerHeard.substring(afterIndex).trim()
            isPausedForTts = true
            stopRecognizerSafely()

            val launchIntent = Intent(this, AssistantLockActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (trailingCommand.isNotEmpty()) {
                    putExtra(AssistantLockActivity.EXTRA_INITIAL_COMMAND, trailingCommand)
                } else {
                    putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, true)
                }
            }
            startActivity(launchIntent)
        }
    }

    private fun matchesWakeWordStrict(heardLower: String, wakeWordLower: String): Int {
        val normHeard = fold(heardLower)
        val normWake = fold(wakeWordLower)
        if (normWake.isBlank()) return -1

        val regex = Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(normWake)}([^\\p{L}\\p{N}]|$)")
        val match = regex.find(normHeard) ?: return -1
        return (match.range.last + 1).coerceAtMost(heardLower.length)
    }

    private fun stopRecognizerSafely() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    private fun fold(s: String): String {
        val d = s.replace("đ", "d")
        return Normalizer.normalize(d, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    companion object {
        const val ACTION_LISTEN_FOR_CALL = "com.vicanton.assistant.ACTION_LISTEN_FOR_CALL"
        const val ACTION_PAUSE_FOR_INTERACTION = "com.vicanton.assistant.ACTION_PAUSE_FOR_INTERACTION"
        const val ACTION_RESUME_AFTER_INTERACTION = "com.vicanton.assistant.ACTION_RESUME_AFTER_INTERACTION"

        fun startService(context: Context, action: String? = null) {
            val intent = Intent(context, AssistantForegroundService::class.java).apply {
                if (action != null) this.action = action
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
