package com.vicanton.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.data.ChatTurn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class AssistantLockActivity : ComponentActivity() {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speechRecognizer: SpeechRecognizer? = null

    private var isListeningState by mutableStateOf(false)
    private var statusTextState by mutableStateOf("Sẵn sàng nghe trên màn hình khóa")
    private var partialTextState by mutableStateOf("")

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceCapture()
        else statusTextState = "Cần cấp quyền Micro để nhận giọng nói"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenFlags()

        val app = applicationContext as ViCantonApp
        val prefs = app.prefs

        setContent {
            val chatHistory by prefs.chatHistory.collectAsState()
            val isSpeaking by app.ttsEngine.isSpeaking.collectAsState()

            LaunchedEffect(Unit) {
                if (intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true) {
                    ensureMicAndListen()
                }
            }

            LockScreenAssistantUi(
                statusText = statusTextState,
                partialText = partialTextState,
                isListening = isListeningState,
                isSpeaking = isSpeaking,
                chatHistory = chatHistory,
                onMicClick = { if (isListeningState) stopVoiceCapture() else ensureMicAndListen() },
                onAnswerCallClick = {
                    val res = app.commandRouter.answerIncomingCall()
                    if (res is CommandResult.Executed) {
                        statusTextState = res.spokenFeedback
                        prefs.appendChatTurn("assistant", res.spokenFeedback)
                        if (prefs.autoSpeakAi.value) app.ttsEngine.speakAssistant(res.spokenFeedback)
                    }
                },
                onStopSpeechClick = { app.ttsEngine.stop() },
                onCloseClick = { finish() }
            )
        }
    }

    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
    }

    private fun ensureMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) startVoiceCapture()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startVoiceCapture() {
        val app = applicationContext as ViCantonApp
        app.ttsEngine.stop()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusTextState = "Thiết bị chưa hỗ trợ nhận diện giọng nói"
            return
        }

        stopVoiceCapture()
        partialTextState = ""

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListeningState = true
                statusTextState = "Đang nghe..."
            }
            override fun onBeginningOfSpeech() { statusTextState = "Đang nhận giọng nói..." }
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                isListeningState = false
                statusTextState = "Đang xử lý..."
            }
            override fun onError(error: Int) {
                isListeningState = false
                statusTextState = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Không nghe rõ, bấm mic để thử lại"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Hết thời gian nghe"
                    SpeechRecognizer.ERROR_AUDIO -> "Lỗi thu âm từ micro"
                    else -> "Lỗi nhận giọng nói ($error)"
                }
            }
            override fun onResults(results: Bundle?) {
                isListeningState = false
                partialTextState = ""
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (spoken.isNotEmpty()) handleSpokenQuery(spoken)
                else statusTextState = "Không nhận được nội dung nói"
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_PARTIAL_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) partialTextState = text
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }

        speechRecognizer = recognizer
        recognizer.startListening(intent)
    }

    private fun stopVoiceCapture() {
        isListeningState = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }
    
