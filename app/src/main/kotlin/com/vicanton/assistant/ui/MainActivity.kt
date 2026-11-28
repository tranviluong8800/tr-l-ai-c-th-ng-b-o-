package com.vicanton.assistant.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vicanton.assistant.ViCantonApp
import com.vicanton.assistant.assistant.CommandResult
import com.vicanton.assistant.data.AppPrefs
import com.vicanton.assistant.data.ChatTurn
import com.vicanton.assistant.data.ReadNotificationItem
import com.vicanton.assistant.service.NotificationReaderService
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

private data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

class MainActivity : ComponentActivity() {

    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speechRecognizer: SpeechRecognizer? = null

    private var isListeningState by mutableStateOf(false)
    private var voiceStatusState by mutableStateOf("Nhấn mic để nói tiếng Việt, Quảng Đông hoặc tiếng Anh")
    private var partialSpokenState by mutableStateOf("")

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            startVoiceInput()
        } else {
            voiceStatusState = "Cần cấp quyền Micro để nhận diện giọng nói"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestInitialRuntimePermissionsIfNeeded()

        val app = applicationContext as ViCantonApp
        val prefs = app.prefs

        setContent {
            val readerEnabled by prefs.readerEnabled.collectAsState()
            val wakeWordEnabled by prefs.wakeWordEnabled.collectAsState()
            val wakeWord by prefs.wakeWord.collectAsState()
            val readerVolume by prefs.readerVolume.collectAsState()
            val speechRate by prefs.speechRate.collectAsState()
            val autoSpeakerOnCall by prefs.autoSpeakerOnCall.collectAsState()
            val selectedPackages by prefs.selectedPackages.collectAsState()
            val replacementDict by prefs.replacementDict.collectAsState()
            val recentNotifications by prefs.recentNotifications.collectAsState()
            val aiProvider by prefs.aiProvider.collectAsState()
            val apiKey by prefs.apiKey.collectAsState()
            val aiModel by prefs.aiModel.collectAsState()
            val autoSpeakAi by prefs.autoSpeakAi.collectAsState()
            val chatHistory by prefs.chatHistory.collectAsState()
            val isSpeaking by app.ttsEngine.isSpeaking.collectAsState()

            var selectedTab by remember { mutableIntStateOf(0) }
            var listenerEnabled by remember { mutableStateOf(isNotificationListenerEnabled(this)) }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        listenerEnabled = isNotificationListenerEnabled(this@MainActivity)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            MainAssistantScreen(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
                listenerEnabled = listenerEnabled,
                onOpenNotificationAccess = {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onOpenAppSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    )
                    startActivity(intent)
                },
                onOpenLockAssistant = {
                    val intent = Intent(this, AssistantLockActivity::class.java).apply {
                        putExtra(AssistantLockActivity.EXTRA_AUTO_LISTEN, true)
                    }
                    startActivity(intent)
                },
                prefs = prefs,
                readerEnabled = readerEnabled,
                wakeWordEnabled = wakeWordEnabled,
                wakeWord = wakeWord,
                readerVolume = readerVolume,
                speechRate = speechRate,
                autoSpeakerOnCall = autoSpeakerOnCall,
                selectedPackages = selectedPackages,
                replacementDict = replacementDict,
                recentNotifications = recentNotifications,
                aiProvider = aiProvider,
                apiKey = apiKey,
                aiModel = aiModel,
                autoSpeakAi = autoSpeakAi,
                chatHistory = chatHistory,
                isSpeaking = isSpeaking,
                isListening = isListeningState,
                voiceStatus = voiceStatusState,
                partialSpoken = partialSpokenState,
                onMicClick = {
                    if (isListeningState) {
                        stopVoiceInput()
                    } else {
                        ensureMicAndStartVoice()
                    }
                },
                onStopSpeech = {
                    app.ttsEngine.stop()
                },
                onSendTextPrompt = { promptText ->
                    handleUserMessage(promptText, prefs, app)
                }
            )
        }
    }

    private fun requestInitialRuntimePermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        if (needed.isNotEmpty()) {
            runtimePermissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun ensureMicAndStartVoice() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startVoiceInput()
        } else {
            runtimePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        }
    }

    private fun startVoiceInput() {
        val app = applicationContext as ViCantonApp
        app.ttsEngine.stop()

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatusState = "Thiết bị không hỗ trợ SpeechRecognizer"
            return
        }

        stopVoiceInput()
        partialSpokenState = ""

        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListeningState = true
                voiceStatusState = "Đang nghe..."
            }

            override fun onBeginningOfSpeech() {
                voiceStatusState = "Đang nhận giọng nói..."
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListeningState = false
                voiceStatusState = "Đang xử lý..."
            }

            override fun onError(error: Int) {
                isListeningState = false
                voiceStatusState = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Không nghe rõ, thử lại nhé"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Hết thời gian nghe"
                    else -> "Lỗi nhận giọng nói ($error)"
                }
            }

            override fun onResults(results: Bundle?) {
                isListeningState = false
                partialSpokenState = ""
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    handleUserMessage(text, app.prefs, app)
                } else {
                    voiceStatusState = "Không nhận diện được câu nói"
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_PARTIAL_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    partialSpokenState = text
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
        recognizer.startListening(intent)
    }

    private fun stopVoiceInput() {
        isListeningState = false
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun handleUserMessage(
        
